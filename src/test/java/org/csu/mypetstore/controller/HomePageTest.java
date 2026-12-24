package org.csu.mypetstore.controller;

import org.csu.mypetstore.dto.CategoryNavigation;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.service.HomeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class HomePageTest {
    @Autowired
    WebApplicationContext context;

    @MockitoBean
    HomeService service;

    private String render(int expectedStatus) throws Exception {
        return MockMvcBuilders.webAppContextSetup(context).build().perform(get("/main"))
                .andExpect(status().is(expectedStatus)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void rendersNavigationAndBothProductLayouts() throws Exception {
        var child = new CategoryNavigation(102L, "DOGS_SUPPLIES", "用品", List.of());
        when(service.findCategoryNavigation()).thenReturn(List.of(
                new CategoryNavigation(1L, "DOGS", "犬类", List.of(child))));
        Product first = new Product();
        first.setId(4L);
        first.setName("犬用<套装>");
        first.setCoverImage("images/products/K9-RTV-11/1.jpg");
        first.setPrice(new BigDecimal("49.9"));
        Product second = new Product();
        second.setId(9L);
        second.setName("锦鲤");
        second.setPrice(BigDecimal.TEN);
        second.setCoverImage("images/missing.jpg");
        when(service.findNewArrivals()).thenReturn(List.of(first, second));
        when(service.findFeaturedProducts()).thenReturn(List.of(first));
        String html = render(200);
        assertThat(html).contains("/category?categoryId=1\"", "/category?categoryId=102\"",
                "/product?id=4", "/product?id=9", "犬用&lt;套装&gt;", "¥10.00",
                "src=\"/images/logo.png\" alt=\"锦鲤\"", "新品上架", "精选推荐")
                .containsOnlyOnce("锦鲤</b>").doesNotContain("本周热卖", "暂无上架商品", "missing.jpg");
        assertThat(html.split("¥49[.]90", -1)).hasSize(3);
    }

    @Test
    void keepsBothHeadingsWhenEmpty() throws Exception {
        String html = render(200);
        assertThat(html).contains("新品上架", "精选推荐").doesNotContain("/product?", "加载失败");
        assertThat(html.split("暂无上架商品", -1)).hasSize(3);
    }

    @Test
    void offersRetryOnFailure() throws Exception {
        when(service.findFeaturedProducts()).thenThrow(new DataAccessResourceFailureException("offline"));
        assertThat(render(500)).contains("首页加载失败", "重新加载").doesNotContain("暂无上架商品", "offline");
    }
}
