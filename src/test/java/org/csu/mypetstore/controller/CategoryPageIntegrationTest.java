package org.csu.mypetstore.controller;

import org.csu.mypetstore.service.CatalogService.Result;
import org.csu.mypetstore.entity.Product;
import java.util.Comparator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional(readOnly = true)
class CategoryPageIntegrationTest {
    private MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private Result search(String query) throws Exception {
        return (Result) mvc.perform(get("/category" + query)).andExpect(status().isOk())
                .andReturn().getModelAndView().getModel().get("catalog");
    }

    @Test
    void followsHomeAndCategoryLinks() throws Exception {
        String home = mvc.perform(get("/main")).andReturn().getResponse().getContentAsString();
        assertThat(home).contains("/category?categoryId=102", "name=\"keyword\"");
        var child = search("?categoryId=102");
        assertThat(child.categoryId()).isEqualTo(1L);
        assertThat(child.productType().name()).isEqualTo("SUPPLIES");
        assertThat(child.products()).isNotEmpty().allMatch(p -> p.getCategoryId() == 102L);
        assertThat(search("?categoryId=1&productType=PETS").products()).allMatch(p -> p.getCategoryId() == 101L);
        assertThat(search("?categoryId=1&pageSize=50").products()).extracting("categoryId").contains(101L, 102L);
    }

    @Test
    @Transactional
    void customChildIsSelectableFromHome(@Autowired org.springframework.jdbc.core.JdbcTemplate db) throws Exception {
        String code = java.util.UUID.randomUUID().toString().substring(0, 12) + "_PETS";
        db.update("INSERT INTO category(code,parent_id,name) VALUES (?,1,?)", code, code);
        Long id = db.queryForObject("SELECT id FROM category WHERE code=?", Long.class, code);
        String home = mvc.perform(get("/main")).andReturn().getResponse().getContentAsString();
        assertThat(home).contains("/category?categoryId=" + id, code);
        var result = search("?categoryId=" + id);
        assertThat(result.categoryId()).isEqualTo(id);
        assertThat(result.categoryName()).isEqualTo(code);
        assertThat(result.products()).isEmpty();
    }

    @Test
    void followsRenderedNextPage() throws Exception {
        String html = mvc.perform(get("/category?productType=SUPPLIES&sort=PRICE_DESC&pageSize=2&keyword=套装"))
                .andReturn().getResponse().getContentAsString();
        var link = java.util.regex.Pattern.compile("href=\"([^\"]+)\">下一页").matcher(html);
        assertThat(link.find()).isTrue();
        var next = mvc.perform(get(URI.create(link.group(1).replace("&amp;", "&"))))
                .andExpect(status().isOk()).andReturn();
        Result result = (Result) next.getModelAndView().getModel().get("catalog");
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.keyword()).isEqualTo("套装");
        assertThat(result.productType().name()).isEqualTo("SUPPLIES");
        assertThat(result.products()).hasSize(2).extracting(org.csu.mypetstore.entity.Product::getPrice).isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    @Test
    void verifiesAllSortOrdersAndFilteredPages() throws Exception {
        var byId = Comparator.comparing(Product::getId);
        var all = search("?pageSize=50");
        assertThat(all.products()).isSortedAccordingTo(Comparator.comparing(Product::getSortOrder).thenComparing(byId));
        assertThat(search("?pageSize=50&sort=PRICE_ASC").products())
                .isSortedAccordingTo(Comparator.comparing(Product::getPrice).thenComparing(byId));
        assertThat(search("?pageSize=50&sort=PRICE_DESC").products())
                .isSortedAccordingTo(Comparator.comparing(Product::getPrice).reversed().thenComparing(byId));
        assertThat(search("?pageSize=50&sort=NEWEST").products())
                .isSortedAccordingTo(Comparator.comparing(Product::getCreatedAt).thenComparing(byId).reversed());
        var second = search("?categoryId=1&productType=PETS&keyword=比格犬&pageSize=1&page=2");
        assertThat(second.total()).isEqualTo(2);
        assertThat(second.products()).extracting(Product::getId).containsExactly(2L);
    }

    @Test
    void checksSearchAndBounds() throws Exception {
        assertThat(search("").products()).hasSize(6);
        assertThat(search("?page=-2").page()).isOne();
        assertThat(search("?page=2147483647").products()).isEmpty();
        assertThat(search("?keyword=K9-BGL-03").total()).isZero();
        assertThat(search("?keyword=_").total()).isZero();
        assertThat(search("?keyword=%").total()).isZero();
        assertThat(search("?keyword= 比格犬 ").total()).isEqualTo(2);
        assertThat(search("?sort=NEWEST&pageSize=50").products()).allMatch(p -> "ON_SALE".equals(p.getStatus()))
                .anyMatch(p -> p.getStock() == 0);
        for (String invalid : new String[]{"sort=SALES", "productType=BAD", "page=2147483648",
                "page=1.5", "pageSize=0", "pageSize=51", "categoryId=x", "keyword=" + "a".repeat(121)}) {
            var page = mvc.perform(get("/category?" + invalid)).andExpect(status().isBadRequest())
                    .andReturn().getResponse().getContentAsString();
            String field = switch (invalid.split("=")[0]) {
                case "sort" -> "排序方式";
                case "productType" -> "商品类型";
                case "page" -> "页码";
                case "pageSize" -> "每页条数";
                case "categoryId" -> "分类编号";
                default -> "搜索关键词";
            };
            assertThat(page).contains(field, "返回全部商品").doesNotContain("Whitelabel", "Exception");
        }
        mvc.perform(get("/category?categoryId=999999")).andExpect(status().isNotFound());
    }
}
