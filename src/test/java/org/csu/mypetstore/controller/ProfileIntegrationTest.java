package org.csu.mypetstore.controller;

import org.csu.mypetstore.service.ProfileService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional
class ProfileIntegrationTest extends CustomerSessionFixture {
    @Autowired JdbcTemplate db;
    @Autowired ProfileService profiles;
    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        signInAs(1L);
        session.setAttribute("csrfToken", "test");
    }

    private MockHttpServletRequestBuilder form(String name, String email, String phone) {
        return post("/profile").session(session).param("_csrf", "test").param("displayName", name)
                .param("email", email).param("phone", phone);
    }

    private String view() throws Exception {
        return mvc.perform(get("/profile").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void savesOwnFieldsAndPreservesOrderSnapshots() throws Exception {
        String snapshots = "SELECT id,receiver_name,receiver_phone,receiver_address FROM sales_order WHERE user_id=1 ORDER BY id";
        var before = db.queryForList(snapshots);
        assertThat(before).isNotEmpty();
        var other = db.queryForMap("SELECT display_name,email,phone FROM store_user WHERE id=2");
        assertThat(view()).contains("林同学", "alice@example.test", "保存资料")
                .contains("/profile/password", "修改登录密码")
                .doesNotContain("bob@example.test", "password_hash", "会员编号");
        mvc.perform(form("  新名字  ", " new@example.test ", "+86 138-0000-0011")).andExpect(redirectedUrl("/profile"));
        assertThat(view()).contains("新名字","new@example.test","+86 138-0000-0011");
        assertThat(mvc.perform(get("/main").session(session)).andReturn().getResponse().getContentAsString())
                .contains("新名字", "href=\"/profile\"");
        assertThat(db.queryForList(snapshots)).isEqualTo(before);
        assertThat(db.queryForMap("SELECT display_name,email,phone FROM store_user WHERE id=2")).isEqualTo(other);
        mvc.perform(form("<小明>", " ", "")).andExpect(redirectedUrl("/profile"));
        assertThat(view()).contains("&lt;小明&gt;").doesNotContain("<小明>");
        assertThat(db.queryForObject("SELECT email IS NULL AND phone IS NULL FROM store_user WHERE id=1", Boolean.class)).isTrue();
    }

    @Test
    void requiresLoginTokenAndOwnFields() throws Exception {
        mvc.perform(get("/profile")).andExpect(redirectedUrl("/login?returnTo=/profile"));
        mvc.perform(post("/profile")).andExpect(redirectedUrl("/login?returnTo=/profile"));
        mvc.perform(post("/profile").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/profile?userId=2").session(session)).andExpect(status().isForbidden());
        for (String key : new String[]{"id","userId","username","role","status","passwordHash","updatedAt"}) {
            mvc.perform(form("不应保存","","").param(key,"2")).andExpect(status().isForbidden());
        }
        mvc.perform(form("不应保存","","").param("displayName","另一个值")).andExpect(status().isBadRequest());
        assertThat(view()).contains("林同学").doesNotContain("不应保存");
    }

    @Test
    void demoLookupsAlsoRequireOwnership() throws Exception {
        for (String url : new String[]{"/demo/user", "/demo/user/page"}) {
            mvc.perform(get(url)).andExpect(redirectedUrl("/login"));
            mvc.perform(get(url).session(session).param("username","alice")).andExpect(status().isOk());
            mvc.perform(get(url).session(session).param("username","bob")).andExpect(status().isNotFound());
        }
    }

    @Test
    void validatesAndEscapesBeforeSaving() throws Exception {
        String page = mvc.perform(form("  ", "bad<mail>", "12x")).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(page).contains("50 个字符", "有效的邮箱", "15 位数字", "bad&lt;mail&gt;");
        mvc.perform(form("名".repeat(51), "", "")).andExpect(status().isBadRequest());
        mvc.perform(form("新名字", "e".repeat(98)+"@a.cn", "")).andExpect(status().isBadRequest());
        mvc.perform(form("新名字", "", "1"+" ".repeat(25)+"234567")).andExpect(status().isBadRequest());
        assertThat(view()).contains("林同学");
        mvc.perform(form("名".repeat(50), "a@example.test", "13800000000")).andExpect(redirectedUrl("/profile"));
    }

    @Test
    void staleLoginCannotOverwriteAccount() {
        var version = (LocalDateTime) session.getAttribute(CustomerSession.VERSION);
        db.update("UPDATE store_user SET updated_at=updated_at + INTERVAL 1 SECOND WHERE id=1");
        assertThatThrownBy(() -> profiles.save(1, version, new ProfileService.Profile("不应保存", null, null)))
                .isInstanceOf(ProfileService.Forbidden.class);
        assertThat(db.queryForObject("SELECT display_name FROM store_user WHERE id=1", String.class)).isEqualTo("林同学");
    }
}
