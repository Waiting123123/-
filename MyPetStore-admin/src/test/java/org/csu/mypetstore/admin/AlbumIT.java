package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.AlbumService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class AlbumIT {
    private static final String BASE = "/products/1/images";
    private static final String PHOTO = "images/products/K9-BGL-03/2.jpg";
    @Autowired AlbumService albums;
    @Autowired JdbcTemplate db;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("adminId", 4L);
        session.setAttribute("adminCsrf", "test");
    }

    private String page(String url) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder save(String url, String path, String alt, String sort) {
        return post(url).session(session).param("_csrf","test").param("imagePath",path)
                .param("altText",alt).param("sortOrder",sort);
    }

    @Test
    void addEditOrderDeleteAndKeepCover() throws Exception {
        var before = albums.read(1);
        var snapshots = db.queryForList("SELECT * FROM sales_order_item ORDER BY id");
        assertThat(snapshots).isNotEmpty();
        assertThat(page("/products/1/edit")).contains(BASE);
        assertThat(page(BASE)).contains("商品相册","确认从此商品相册", "data-src=\"/"+PHOTO+"\"");
        mvc.perform(save(BASE,PHOTO," <侧面> ","0")).andExpect(redirectedUrl(BASE));
        var first = albums.read(1).photos().getFirst();
        assertThat(first.altText()).isEqualTo("<侧面>");
        String edit = BASE+"/"+first.id()+"/edit";
        assertThat(page(edit)).contains("&lt;侧面&gt;", "保存修改").doesNotContain("<侧面>");
        mvc.perform(save(edit,"images/logo.png"," ","20")).andExpect(redirectedUrl(BASE));
        var rows = albums.read(1).photos();
        assertThat(rows.get(2).id()).isEqualTo(first.id());
        assertThat(rows.get(2).altText()).isNull();
        assertThat(rows.get(2).imagePath()).isEqualTo("images/logo.png");
        mvc.perform(post(BASE+"/"+first.id()+"/delete").session(session).param("_csrf","test"))
                .andExpect(redirectedUrl(BASE));
        var after = albums.read(1);
        assertThat(after.photos()).isEqualTo(before.photos());
        assertThat(after.product()).usingRecursiveComparison().isEqualTo(before.product());
        assertThat(db.queryForList("SELECT * FROM sales_order_item ORDER BY id")).isEqualTo(snapshots);
        mvc.perform(get("/"+PHOTO)).andExpect(status().isOk());
    }

    @Test
    void rejectCrossProductAndMissingTargets() throws Exception {
        var other = albums.read(2).photos();
        String wrong = BASE+"/"+other.getFirst().id();
        mvc.perform(get(wrong+"/edit").session(session)).andExpect(status().isNotFound());
        mvc.perform(save(wrong+"/edit",PHOTO,"","1")).andExpect(status().isNotFound());
        mvc.perform(post(wrong+"/delete").session(session).param("_csrf","test")).andExpect(status().isNotFound());
        mvc.perform(save("/products/999999/images",PHOTO,"","2")).andExpect(status().isNotFound());
        mvc.perform(get("/products/bad/images").session(session)).andExpect(status().isBadRequest());
        assertThat(albums.read(2).photos()).isEqualTo(other);
    }

    @Test
    void rejectUnknownResourcesAndInvalidFields() throws Exception {
        var before = albums.read(1).photos();
        for (String path : new String[]{"", "images/missing.jpg","https://example.test/a.jpg",
                "images/../logo.png", "images/%2e%2e/logo.png","images/LOGO.png", "images/logo.png?abc",
                "C:/images/logo.png", "javascript:alert(1)", "a".repeat(256)}) {
            mvc.perform(save(BASE,path,"","0")).andExpect(status().isBadRequest());
        }
        for (String sort : new String[]{"","-1","2.2","2147483648"}) {
            mvc.perform(save(BASE,PHOTO,"",sort)).andExpect(status().isBadRequest());
        }
        mvc.perform(save(BASE,PHOTO,"字".repeat(121),"1")).andExpect(status().isBadRequest());
        assertThat(albums.read(1).photos()).isEqualTo(before);
    }

    @Test
    void requireAdminAndToken() throws Exception {
        mvc.perform(get(BASE)).andExpect(redirectedUrl("/login"));
        mvc.perform(post(BASE+"/1/delete").session(session)).andExpect(status().isForbidden());
        mvc.perform(get(BASE+"/1/delete").session(session)).andExpect(status().isMethodNotAllowed());
        session.setAttribute("adminId",1L);
        mvc.perform(save(BASE,PHOTO,"","0")).andExpect(redirectedUrl("/login"));
    }
}
