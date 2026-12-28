package org.csu.mypetstore.controller;

import org.csu.mypetstore.service.CustomerAuthService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional
class PasswordIntegrationTest extends CustomerSessionFixture {
    private static final String PATH = "/profile/password";
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String current = "A!" + UUID.randomUUID().toString().substring(0, 16);
    private final String next = "B!" + UUID.randomUUID().toString().substring(0, 16);
    @Autowired JdbcTemplate db;
    @Autowired CustomerAuthService auth;
    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        db.update("UPDATE store_user SET password_hash=? WHERE id=1", encoder.encode(current));
        signInAs(1L);
        session.setAttribute("csrfToken", "test");
    }

    private MockHttpServletRequestBuilder form(String old, String value, String confirmation) {
        return post(PATH).session(session).param("_csrf", "test").param("currentPassword", old)
                .param("newPassword", value).param("confirmPassword", confirmation);
    }

    private String hash() {
        return db.queryForObject("SELECT password_hash FROM store_user WHERE id=1", String.class);
    }

    @Test
    void changesOnlyOwnPasswordAndInvalidatesCurrentSession() throws Exception {
        var other = new MockHttpSession();
        other.setAttribute("customerId", 1L);
        other.setAttribute("customerVersion", session.getAttribute("customerVersion"));
        var old = hash();
        var bob = db.queryForObject("SELECT password_hash FROM store_user WHERE id=2", String.class);
        var result = mvc.perform(form(current, next, next))
                .andExpect(redirectedUrl("/login")).andExpect(flash().attribute("passwordChanged",true)).andReturn();
        assertThat(session.isInvalid()).isTrue();
        assertThat(result.getRequest().getSession().getAttribute("customerId")).isNull();
        mvc.perform(get("/profile").session(other)).andExpect(status().isOk());
        assertThat(encoder.matches(next, hash())).isTrue();
        assertThat(hash().equals(old)).isFalse();
        assertThat(auth.authenticate("alice", current)).isEmpty();
        assertThat(auth.authenticate("alice", next)).isPresent();
        assertThat(bob.equals(db.queryForObject("SELECT password_hash FROM store_user WHERE id=2", String.class))).isTrue();
    }

    @Test
    void validatesWithoutEchoingCredentials() throws Exception {
        var before = hash();
        String page = mvc.perform(get(PATH).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(page).contains("修改登录密码", "currentPassword", "confirmPassword").doesNotContain("验证码", current, before);
        for (String value : new String[]{current, "a1!2345", "A".repeat(32)+"1", "12345678", "abcdefgh",
                "!!!!!!!!", "abc 1234", "abc\u30001234", "猫".repeat(24)+"1"}) {
            var html = mvc.perform(form(current,value,value)).andExpect(status().isBadRequest())
                    .andReturn().getResponse().getContentAsString();
            assertThat(html).contains("role=\"alert\"").doesNotContain(current, before, value);
        }
        var wrong = mvc.perform(form("wrong",next,next)).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(wrong).contains("当前密码不正确").doesNotContain(next);
        var mismatch = mvc.perform(form(current,next,next+"x")).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(mismatch).contains("两次输入的新密码不一致").doesNotContain(next);
        assertThat(hash().equals(before)).isTrue();
        assertThat(session.isInvalid()).isFalse();
    }

    @Test
    void acceptsBoundaryLengths() {
        var version = (LocalDateTime) session.getAttribute("customerVersion");
        String old = current;
        for (var value : new String[]{"abcd1234", "a".repeat(31)+"!", "猫".repeat(23)+"1bc"}) {
            assertThat(auth.changePassword(1,version,old,value,value)).isEqualTo(CustomerAuthService.PasswordResult.CHANGED);
            old = value;
        }
    }

    @Test
    void requiresValidOwnerAndToken() throws Exception {
        var before = hash();
        mvc.perform(get(PATH)).andExpect(redirectedUrl("/login?returnTo=/profile/password"));
        mvc.perform(post(PATH)).andExpect(redirectedUrl("/login?returnTo=/profile/password"));
        mvc.perform(post(PATH).session(session)).andExpect(status().isForbidden());
        mvc.perform(form(current,next,next).param("userId","2")).andExpect(status().isForbidden());
        mvc.perform(form(current,next,next).param("newPassword","extra")).andExpect(status().isBadRequest());
        assertThat(hash().equals(before)).isTrue();
    }

    @Test
    void rejectsDisabledAccountAtBothChecks() throws Exception {
        var before = hash();
        var version = (LocalDateTime) session.getAttribute("customerVersion");
        db.update("UPDATE store_user SET status='DISABLED' WHERE id=1");
        assertThat(auth.changePassword(1, version, current, next, next))
                .isEqualTo(CustomerAuthService.PasswordResult.FORBIDDEN);
        mvc.perform(form(current,next,next)).andExpect(redirectedUrl("/login?returnTo=/profile/password"));
        assertThat(session.isInvalid()).isTrue();
        assertThat(hash().equals(before)).isTrue();
    }
}
