package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.ProductService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class InventoryIT {
    @Autowired ProductService products;
    @Autowired JdbcTemplate db;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("adminId", db.queryForObject("SELECT id FROM store_user WHERE username='admin'", Long.class));
        session.setAttribute("adminCsrf", "test");
    }

    @Test
    void protectedSearchAndPaging() throws Exception {
        mvc.perform(get("/inventory")).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/inventory/1/restock").param("quantity","1")).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/inventory/1/restock").session(session).param("quantity","1"))
                .andExpect(status().isForbidden());
        String html = mvc.perform(get("/inventory?categoryId=101&rootId=1&keyword=比格犬&status=ON_SALE&pageSize=1")
                .session(session)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("K9-BGL-03","/inventory/1/restock","增加件数","下一页","categoryId=101")
                .doesNotContain("name=\"stock\"","name=\"version\"");
        mvc.perform(get("/inventory?pageSize=0").session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void addsToLatestValueAndRejectsStaleEdit() throws Exception {
        var initial = products.find(1);
        db.update("UPDATE product SET stock=stock-2,version=version+1 WHERE id=1");
        mvc.perform(post("/inventory/1/restock?page=2").session(session).param("_csrf","test")
                .param("quantity","3").param("stock","9999").param("version","0"))
                .andExpect(redirectedUrl("/inventory?page=2")).andExpect(flash().attributeExists("notice"));
        var current = products.find(1);
        assertThat(current.getStock()).isEqualTo(initial.getStock()+1);
        assertThat(current.getVersion()).isEqualTo(initial.getVersion()+2);
        assertThat(current.getStatus()).isEqualTo(initial.getStatus());
        mvc.perform(post("/products/1/edit").session(session).param("_csrf","test")
                .param("version",String.valueOf(current.getVersion()-1))).andExpect(status().isConflict());
    }

    @Test
    void rejectsBadQuantitiesAndMissingId() throws Exception {
        var initial = products.find(1);
        for (String q : new String[]{"", "0", "-2", "1.5", "1e2", "abc", "2147483648"}) {
            mvc.perform(post("/inventory/1/restock").session(session).param("_csrf","test").param("quantity",q))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/inventory/999999999/restock").session(session).param("_csrf","test")
                .param("quantity","1")).andExpect(status().isNotFound());
        var current = products.find(1);
        assertThat(current.getStock()).isEqualTo(initial.getStock());
        assertThat(current.getVersion()).isEqualTo(initial.getVersion());
    }

    @Test
    void permitsIntLimitWithoutRepublishingAndRejectsOverflow() throws Exception {
        db.update("UPDATE product SET stock=2147483646,status='DRAFT' WHERE id=1");
        var before = products.find(1);
        var result = products.restock(1,"1");
        assertThat(result.stock()).isEqualTo(Integer.MAX_VALUE);
        mvc.perform(post("/inventory/1/restock").session(session).param("_csrf","test").param("quantity","1"))
                .andExpect(status().isBadRequest());
        var current = products.find(1);
        assertThat(current.getStock()).isEqualTo(Integer.MAX_VALUE);
        assertThat(current.getVersion()).isEqualTo(before.getVersion()+1);
        assertThat(current.getStatus()).isEqualTo("DRAFT");
    }
}
