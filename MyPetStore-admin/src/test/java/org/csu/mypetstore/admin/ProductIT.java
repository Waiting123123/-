package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.ProductService;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ProductIT {
    @Autowired ProductService products;
    @Autowired JdbcTemplate db;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();
    String sku = UUID.randomUUID().toString();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("adminId", db.queryForObject("SELECT id FROM store_user WHERE username='admin'", Long.class));
        session.setAttribute("adminCsrf", "test");
    }

    private MockHttpServletRequestBuilder form(String url) {
        return post(url).session(session).param("_csrf","test").param("name","测试商品")
                .param("categoryId","101").param("price","10.50").param("sortOrder","1")
                .param("summary","<样例>").param("description","<script>alert(1)</script>");
    }

    private long create() throws Exception {
        mvc.perform(form("/products").param("sku",sku).param("stock","0").param("status","ON_SALE"))
                .andExpect(redirectedUrl("/products"));
        return db.queryForObject("SELECT id FROM product WHERE sku=?",Long.class,sku);
    }

    @Test
    void lifecycleAndReadonlyFields() throws Exception {
        long id = create();
        String url = "/products/" + id;
        assertThat(products.find(id).getStatus()).isEqualTo("DRAFT");
        String html = mvc.perform(get(url+"/edit").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains(sku, "readonly", "&lt;script&gt;").doesNotContain("name=\"stock\"", "name=\"sku\"");
        for (String key : new String[]{"status","sku","stock"}) {
            mvc.perform(form(url+"/edit").param("version","0").param(key,"7")).andExpect(status().isBadRequest());
        }
        mvc.perform(form(url+"/edit").param("version","0")).andExpect(redirectedUrl("/products"));
        mvc.perform(post(url+"/status").session(session).param("_csrf","test").param("version","1")
                .param("status","ON_SALE")).andExpect(redirectedUrl("/products"));
        assertThat(products.find(id).getStock()).isZero();
        assertThat(products.find(id).getStatus()).isEqualTo("ON_SALE");
        mvc.perform(post(url+"/status").session(session).param("_csrf","test").param("version","1")
                .param("status","DRAFT")).andExpect(status().isConflict());
        products.changeStatus(id,"2","DRAFT");
        assertThat(products.find(id).getVersion()).isEqualTo(3L);
    }

    @Test
    void staleEditAfterPurchase() throws Exception {
        var p = products.find(4);
        db.update("UPDATE product SET stock=stock-1, version=version+1 WHERE id=4");
        String html = mvc.perform(form("/products/4/edit").param("version",p.getVersion().toString()))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("商品已发生变化，请刷新后重试");
        assertThat(products.find(4).getStock()).isEqualTo(p.getStock()-1);
        assertThat(products.find(4).getName()).isEqualTo(p.getName());
    }

    @Test
    void filtersAndPagination() throws Exception {
        assertThat(mvc.perform(get("/products?rootId=1&categoryId=101&status=ON_SALE&pageSize=1").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .contains("下一页","categoryId=101","status=ON_SALE","rootId=1","pageSize=1","下架");
        assertThat(products.search(Map.of("keyword"," 比格犬 ","status","ON_SALE")).rows())
                .isNotEmpty().allMatch(p -> p.getName().contains("比格犬") && "ON_SALE".equals(p.getStatus()));
        assertThat(products.search(Map.of("keyword","K9-BGL-03")).rows()).isEmpty();
        assertThat(products.search(Map.of("rootId","1","status","DRAFT")).rows())
                .allMatch(p -> p.getCategoryId() == 101 || p.getCategoryId() == 102);
        for (var param : new String[]{"status=BAD","page=1.5","pageSize=51","rootId=2&categoryId=101",
                "categoryId=1","rootId=101","keyword="+"x".repeat(121)}) {
            mvc.perform(get("/products?"+param).session(session)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/products/99999999/edit").session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/products")).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/products/4/status").session(session)).andExpect(status().isForbidden());
    }

    @Test
    void invalidInput() throws Exception {
        create();
        mvc.perform(form("/products").param("sku",sku.toUpperCase()).param("stock","1"))
                .andExpect(status().isBadRequest()).andExpect(model().attribute("problem","SKU 已存在"));
        for (var entry : new String[][]{{"price","0"},{"price","1.001"},{"price","10000000000"},
                {"categoryId","1"},{"categoryId","99999999"},{"stock","-1"},{"sortOrder","-1"},
                {"sku","x".repeat(41)},{"name"," "},{"name","x".repeat(121)},{"summary","x".repeat(501)},
                {"coverImage","images/../logo.png"},{"coverImage","https://example.org/x.jpg"}}) {
            var fields = new java.util.HashMap<>(Map.of("name","样品","sku",UUID.randomUUID().toString(),
                    "price","1","categoryId","101","stock","2"));
            fields.put(entry[0],entry[1]);
            var request = post("/products").session(session).param("_csrf","test");
            fields.forEach(request::param);
            mvc.perform(request).andExpect(status().isBadRequest()).andExpect(model().attributeExists("problem"));
        }
    }
}
