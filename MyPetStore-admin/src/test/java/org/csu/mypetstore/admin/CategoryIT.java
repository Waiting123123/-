package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.CategoryService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class CategoryIT {
    @Autowired CategoryService service;
    @Autowired JdbcTemplate db;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();
    String prefix = UUID.randomUUID().toString().substring(0, 10);

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("adminId", db.queryForObject("SELECT id FROM store_user WHERE username='admin'", Long.class));
        session.setAttribute("adminCsrf", "test");
    }

    private long id(String code) {
        return db.queryForObject("SELECT id FROM category WHERE code=?", Long.class, code);
    }

    @Test
    void managesTwoLevels() throws Exception {
        mvc.perform(get("/categories")).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/categories").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/categories").session(session).param("_csrf","test")
                        .param("name", " " + prefix + " ").param("code", " " + prefix + " ").param("sortOrder","1"))
                .andExpect(redirectedUrl("/categories"));
        String parent = Long.toString(id(prefix));
        assertThat(mvc.perform(get("/categories/new").param("parentId", parent).session(session))
                .andReturn().getResponse().getContentAsString()).contains(prefix, "selected");
        mvc.perform(post("/categories").session(session).param("_csrf", "test").param("parentId", parent)
                        .param("code", prefix+"B").param("name", "<玩具>").param("sortOrder", "0"))
                .andExpect(redirectedUrl("/categories"));
        long child = id(prefix+"B");
        var html = mvc.perform(get("/categories").session(session).param("keyword", prefix))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).containsSubsequence(prefix, "&lt;玩具&gt;").contains("新增二级", "删除", "退出登录");
        assertThat(mvc.perform(get("/categories/"+child+"/edit").session(session))
                .andReturn().getResponse().getContentAsString()).contains("readonly", prefix+"B");
        mvc.perform(post("/categories/"+child+"/edit").session(session).param("_csrf","test")
                .param("name","新名称").param("sortOrder","12")).andExpect(redirectedUrl("/categories"));
        assertThat(service.find(child).getName()).isEqualTo("新名称");
        assertThat(service.find(child).getSortOrder()).isEqualTo(12);
        mvc.perform(post("/categories/"+parent+"/delete").session(session).param("_csrf","test"))
                .andExpect(flash().attributeExists("warning"));
        for (String key : new String[]{Long.toString(child),parent}) {
            mvc.perform(post("/categories/"+key+"/delete").session(session).param("_csrf","test"))
                    .andExpect(flash().attributeExists("notice"));
        }
        assertThat(service.list(prefix,1,10).total()).isZero();
    }

    @Test
    void invalidAndTamperedFields() throws Exception {
        service.create(prefix, prefix, "", "0");
        String parent = Long.toString(id(prefix));
        service.create(prefix+"A", "Food", parent, "0");
        long child = id(prefix+"A");
        service.create(prefix+"B", "food", "1", "1");
        for (String[] fields : new String[][]{
                {prefix.toUpperCase(), "other", "", "0"}, {prefix+"C", "food", parent, "0"},
                {"X", prefix.toUpperCase(), "", "0"}, {"Y","other",Long.toString(child),"0"},
                {"Z", "name","999999999","1"}, {" ", "name","","0"}, {"x".repeat(33),"name","","1"},
                {"x","n".repeat(51),"","1"}, {"x"," ","","1"}, {"x","name","","-1"}, {"x","name","","2147483648"}}) {
            mvc.perform(post("/categories").session(session).param("_csrf","test").param("code",fields[0])
                            .param("name",fields[1]).param("parentId",fields[2]).param("sortOrder",fields[3]))
                    .andExpect(status().isBadRequest()).andExpect(model().attributeExists("problem"));
        }
        for (String field : new String[]{"code","parentId"}) {
            mvc.perform(post("/categories/"+child+"/edit").session(session).param("_csrf","test")
                    .param(field, Long.toString(child)).param("name","changed").param("sortOrder","1"))
                    .andExpect(status().isBadRequest());
        }
        assertThat(service.find(child).getName()).isEqualTo("Food");
        assertThat(service.find(child).getParentId()).isEqualTo(Long.valueOf(parent));
        assertThat(service.find(child).getCode()).isEqualTo(prefix+"A");
    }

    @Test
    void draftReferencePreventsDeletion() throws Exception {
        service.create(prefix, prefix, "1", "0");
        long child = id(prefix);
        assertThat(db.update("UPDATE product SET category_id=? WHERE status='DRAFT' LIMIT 1", child)).isOne();
        mvc.perform(post("/categories/"+child+"/delete").session(session).param("_csrf","test"))
                .andExpect(flash().attributeExists("warning"));
        assertThat(service.find(child).getCode()).isEqualTo(prefix);
    }

    @Test
    void pagingAndErrors() throws Exception {
        assertThat(mvc.perform(get("/categories?pageSize=2").session(session)).andReturn()
                .getResponse().getContentAsString()).contains("下一页");
        for (String path : new String[]{"?pageSize=0","?page=bad","?pageSize=51","?keyword="+"x".repeat(51)}) {
            mvc.perform(get("/categories"+path).session(session)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/categories/999999999/edit").session(session)).andExpect(status().isNotFound());
    }
}
