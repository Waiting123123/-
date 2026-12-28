package org.csu.mypetstore.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional(readOnly = true)
class LoginIntegrationTest {
    private MockMvc mvc;
    private MockHttpSession guest;
    private String token;
    private String password;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        var page = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn();
        guest = (MockHttpSession) page.getRequest().getSession(false);
        token = (String) guest.getAttribute("csrfToken");
        assertThat(page.getResponse().getContentAsString()).contains(token).doesNotContain("验证码", "注册");
        var sql = new ClassPathResource("database/02-schema-with-demo.sql").getContentAsString(StandardCharsets.UTF_8);
        var match = Pattern.compile("教学演示密码统一为 (.*?)；").matcher(sql);
        assertThat(match.find()).isTrue();
        password = match.group(1);
    }

    private MockHttpSession login(String target, String expected) throws Exception {
        String before = guest.getId();
        var result = mvc.perform(post("/login").session(guest).param("_csrf", token)
                        .param("username", " alice ").param("password", password).param("returnTo", target))
                .andExpect(redirectedUrl(expected)).andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(before);
        assertThat(session.getAttribute("customerId")).isEqualTo(1L);
        return session;
    }

    @Test
    void rendersIdentityAndLogsOut() throws Exception {
        var session = login("/product?id=4", "/product?id=4");
        for (String url : new String[]{"/main", "/category", "/product?id=4"}) {
            String html = mvc.perform(get(url).session(session)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(html).contains("林同学", "/logout", "退出").doesNotContain("会员登录", password);
        }
        mvc.perform(post("/logout").session(session).param("_csrf", token)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).param("_csrf", (String) session.getAttribute("csrfToken")))
                .andExpect(redirectedUrl("/main"));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/orders")).andExpect(redirectedUrl("/login?returnTo=/orders"));
    }

    @Test
    void blocksInvalidAccountsWithoutEchoingPasswords() throws Exception {
        for (String name : new String[]{"alice", "disabled", "admin", "missing-user", " ", "a".repeat(51)}) {
            String input = name.equals("alice") ? password + " " : password;
            var response = mvc.perform(post("/login").session(guest).param("_csrf", token)
                    .param("username", name).param("password", input)).andExpect(status().isOk()).andReturn();
            assertThat(response.getResponse().getContentAsString())
                    .contains("账号或密码错误，或账号不可用").doesNotContain(password);
            assertThat(guest.getAttribute("customerId")).isNull();
        }
    }

    @Test
    void rejectsForgedRequestsAndExternalReturn() throws Exception {
        mvc.perform(post("/login").session(guest)).andExpect(status().isForbidden());
        mvc.perform(get("/logout")).andExpect(status().isMethodNotAllowed());
        login("//example.org/product", "/main");
    }

    @Test
    void returnsToProfileAfterLogin() throws Exception {
        login("/profile", "/profile");
    }

    @Test
    void returnsToFilteredListWithRotatedToken() throws Exception {
        String target = "/category?categoryId=1&keyword=%E7%8A%AC&page=2";
        var session = login(target, target);
        assertThat(session.getAttribute("csrfToken")).isNotNull().isNotEqualTo(token);
    }

    @Test
    void rejectsSessionFromBeforeReactivation() throws Exception {
        var session = login("/main", "/main");
        var version = (java.time.LocalDateTime) session.getAttribute(CustomerSession.VERSION);
        session.setAttribute(CustomerSession.VERSION, version.minusSeconds(1));
        mvc.perform(get("/orders").session(session)).andExpect(redirectedUrl("/login?returnTo=/orders"));
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void clearsInvalidSession() throws Exception {
        guest.setAttribute("customerId", 3L);
        mvc.perform(get("/cart").session(guest)).andExpect(redirectedUrl("/login?returnTo=/cart"));
        assertThat(guest.isInvalid()).isTrue();
    }
}
