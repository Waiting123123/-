package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.CustomerService;
import org.csu.mypetstore.admin.service.CustomerService.Filter;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class CustomerIT {
    @Autowired JdbcTemplate db;
    @Autowired CustomerService customers;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("adminId", 4L);
        session.setAttribute("adminCsrf", "test");
    }

    private String getPage(String path, int code) throws Exception {
        return mvc.perform(get(path).session(session)).andExpect(status().is(code))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void onlyCustomerRowsAndLiteralSearch() throws Exception {
        var result = customers.search(Filter.parse(Map.of()));
        assertThat(result.rows()).extracting("id").containsExactlyElementsOf(
                db.queryForList("SELECT id FROM store_user WHERE role='CUSTOMER' ORDER BY id LIMIT 10", Long.class));
        assertThat(getPage("/main", 200)).contains("/users", "用户管理");
        assertThat(getPage("/users?username= LIC &status=ENABLED", 200))
                .contains("alice", "禁用", "/users/1/status", "confirm(")
                .doesNotContain("/users/4/status", "bob", "password_hash", "example.test");
        assertThat(getPage("/users?status=DISABLED", 200)).contains("/users/3/status").doesNotContain("/users/1/status");
        assertThat(getPage("/users?username=admin", 200)).doesNotContain("/users/4/status");
        for (String part : new String[]{"_", "%"}) {
            assertThat(customers.search(new Filter(part, "ALL", 1, 10)).rows())
                    .allMatch(row -> row.username().contains(part));
        }
    }

    @Test
    void paginationAndValidation() throws Exception {
        assertThat(getPage("/users?status=ENABLED&pageSize=1&page=-1", 200))
                .contains("下一页", "status=ENABLED", "pageSize=1", "page=2", "/users/1/status")
                .doesNotContain("/users/2/status");
        assertThat(getPage("/users?status=ENABLED&pageSize=1&page=2", 200)).contains("/users/2/status");
        assertThat(getPage("/users?page=99999", 200)).contains("返回第一页");
        for (var arg : new String[]{"page=bad", "pageSize=0", "pageSize=51", "status=ADMIN", "username=" + "a".repeat(51)}) {
            assertThat(getPage("/users?" + arg, 400)).contains("返回用户管理");
        }
    }

    private LocalDateTime timestamp() {
        return db.queryForObject("SELECT updated_at FROM store_user WHERE id=1", LocalDateTime.class);
    }

    @Test
    void transitionsOnlyOnceAndKeepFilters() throws Exception {
        var version = timestamp();
        mvc.perform(post("/users/1/status").session(session).param("_csrf","test").param("target","DISABLED")
                        .param("username","ali").param("status","ENABLED").param("pageSize","5"))
                .andExpect(redirectedUrl("/users?username=ali&status=ENABLED&page=1&pageSize=5"));
        var disabled = timestamp();
        assertThat(disabled).isAfter(version);
        mvc.perform(post("/users/1/status").session(session).param("_csrf","test").param("target","DISABLED"))
                .andExpect(flash().attribute("notice","账号 ID 1 已禁用，无需重复操作。"));
        assertThat(timestamp()).isEqualTo(disabled);
        assertThat(customers.changeStatus(1,"ENABLED")).isEqualTo(CustomerService.Result.UPDATED);
        var enabled = timestamp();
        assertThat(enabled).isAfter(disabled);
        assertThat(customers.changeStatus(1,"ENABLED")).isEqualTo(CustomerService.Result.UNCHANGED);
        assertThat(timestamp()).isEqualTo(enabled);
    }

    @Test
    void rejectsInvalidTargetsAndForgedRequests() throws Exception {
        mvc.perform(get("/users")).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/users/1/status").session(session).param("target","DISABLED")).andExpect(status().isForbidden());
        mvc.perform(post("/users/1/status").session(session).param("_csrf","test").param("target","ADMIN"))
                .andExpect(status().isBadRequest());
        for (long id : new long[]{4, Long.MAX_VALUE}) {
            mvc.perform(post("/users/"+id+"/status").session(session).param("_csrf","test").param("target","DISABLED")
                    .param("role","CUSTOMER")).andExpect(status().isForbidden());
        }
        session.setAttribute("adminId", 2L);
        mvc.perform(post("/users/1/status").session(session).param("_csrf","test").param("target","DISABLED"))
                .andExpect(redirectedUrl("/login"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM store_user WHERE id IN (1,4) AND status='ENABLED'", Integer.class))
                .isEqualTo(2);
    }
}
