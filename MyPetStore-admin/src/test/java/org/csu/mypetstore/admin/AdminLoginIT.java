package org.csu.mypetstore.admin;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class AdminLoginIT {
    @Autowired JdbcTemplate db;
    MockMvc mvc;
    MockHttpSession guest;
    String token;
    final String name = "test-" + UUID.randomUUID();
    final String password = " " + UUID.randomUUID() + " ";

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        db.update("INSERT INTO store_user(username,password_hash,display_name,role,status) VALUES(?,?,?,'ADMIN','ENABLED')",
                name, new BCryptPasswordEncoder().encode(password), "测试管理员");
        var result = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn();
        guest = (MockHttpSession) result.getRequest().getSession(false);
        token = (String) guest.getAttribute("adminCsrf");
        assertThat(result.getResponse().getContentAsString()).contains(token);
    }

    private MockHttpSession login() throws Exception {
        var result = mvc.perform(post("/login").session(guest).param("_csrf", token)
                .param("username", " " + name + " ").param("password", password))
                .andExpect(redirectedUrl("/main")).andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(guest.isInvalid()).isTrue();
        assertThat(session.getAttribute("adminCsrf")).isNotEqualTo(token);
        assertThat(session.getAttribute("adminId")).isInstanceOf(Long.class);
        return session;
    }

    @Test
    void protectsDashboardAndLogout() throws Exception {
        mvc.perform(get("/main")).andExpect(redirectedUrl("/login"));
        guest.setAttribute("customerId", 1L);
        mvc.perform(get("/").session(guest)).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/login").session(guest)).andExpect(status().isForbidden());
        var session = login();
        assertThat(mvc.perform(get("/main").session(session)).andReturn().getResponse().getContentAsString())
                .contains("测试管理员", "退出登录", "控制台").doesNotContain(password);
        mvc.perform(post("/logout").session(session).param("_csrf", token)).andExpect(status().isForbidden());
        mvc.perform(get("/logout").session(session)).andExpect(status().isMethodNotAllowed());
        mvc.perform(post("/logout").session(session).param("_csrf", (String) session.getAttribute("adminCsrf")))
                .andExpect(redirectedUrl("/login"));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/main")).andExpect(redirectedUrl("/login"));
    }

    private void denied(String username, String input) throws Exception {
        var html = mvc.perform(post("/login").session(guest).param("_csrf", token)
                        .param("username", username).param("password", input))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("账号或密码错误，或账号不可用").doesNotContain(input);
        assertThat(guest.getAttribute("adminId")).isNull();
    }

    @Test
    void rejectsWrongPasswordMissingDisabledAndCustomer() throws Exception {
        denied(name, password.strip());
        denied("missing-" + UUID.randomUUID(), password);
        db.update("UPDATE store_user SET status='DISABLED' WHERE username=?", name);
        denied(name, password);
        db.update("UPDATE store_user SET role='CUSTOMER',status='ENABLED' WHERE username=?", name);
        denied(name, password);
    }

    @Test
    void revokesActiveSessionWhenDisabled() throws Exception {
        var session = login();
        db.update("UPDATE store_user SET status='DISABLED' WHERE username=?", name);
        mvc.perform(get("/main").session(session)).andExpect(redirectedUrl("/login"));
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void revokesActiveSessionAfterRoleChange() throws Exception {
        var session = login();
        db.update("UPDATE store_user SET role='CUSTOMER' WHERE username=?", name);
        mvc.perform(get("/main").session(session)).andExpect(redirectedUrl("/login"));
        assertThat(session.isInvalid()).isTrue();
    }
}
