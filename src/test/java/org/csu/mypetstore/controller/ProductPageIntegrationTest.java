package org.csu.mypetstore.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.csu.mypetstore.entity.ProductImage;
import org.csu.mypetstore.mapper.ProductImageMapper;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional(readOnly = true)
class ProductPageIntegrationTest {
    private MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private String render(String url, int code) throws Exception {
        return mvc.perform(get(url)).andExpect(status().is(code))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void followsBothEntryPoints() throws Exception {
        for (String page : new String[]{"/main", "/category"}) {
            var link = Pattern.compile("href=\"(/product\\?id=\\d+)\"").matcher(render(page, 200));
            assertThat(link.find()).isTrue();
            assertThat(render(link.group(1), 200)).contains("商品详情", "productImage", "SKU ·");
        }
    }

    @Test
    void showsBreadcrumbAlbumAndQuantity() throws Exception {
        String html = render("/product?id=4", 200);
        assertThat(html).contains("犬用出行套装", "K9-LEASH-01", "¥49.90", "库存 80 件",
                "/category?categoryId=1\"", "/category?categoryId=102\"", "max=\"80\"", "value=\"1\"")
                .doesNotContain("立即购买", "加入购物车", "会员价", "你可能还喜欢");
        assertThat(html.substring(html.indexOf("product-thumbs"))).containsSubsequence(
                "K9-RTV-11/1.jpg", "K9-RTV-11/2.jpg", "K9-RTV-11/3.jpg", "K9-RTV-11/4.jpg");
        assertThat(render("/product?id=16", 200)).contains("max=\"99\"");
        assertThat(render("/product?id=6", 200)).contains("max=\"1\"");
    }

    @Test
    @Transactional
    void reflectsAlbumChangesAndFallsBackToCover(@Autowired ProductImageMapper images) throws Exception {
        String url = "/product?id=1";
        String path = "images/products/K9-BGL-03/2.jpg";
        var extra = new ProductImage();
        extra.setProductId(1L);
        extra.setImagePath(path);
        extra.setAltText("第二张<新增>");
        extra.setSortOrder(0);
        images.insert(extra);
        String page = render(url, 200);
        String thumbs = page.substring(page.indexOf("product-thumbs"));
        assertThat(thumbs).containsSubsequence(path, "第二张&lt;新增&gt;", "K9-BGL-03/1.jpg", path);
        extra.setSortOrder(60);
        extra.setAltText("更新说明");
        images.updateById(extra);
        page = render(url, 200);
        assertThat(page.substring(page.indexOf("product-thumbs")))
                .containsSubsequence("K9-BGL-03/4.jpg", path, "更新说明").doesNotContain("第二张&lt;新增&gt;");
        images.deleteByMap(java.util.Map.of("product_id", 1L));
        page = render(url, 200);
        assertThat(page.substring(page.indexOf("product-thumbs")))
                .containsOnlyOnce("class=\"thumb-btn is-active\"").contains("K9-BGL-03/1.jpg").doesNotContain(path);
    }

    @Test
    void fallsBackForMissingAlbumAndImage() throws Exception {
        var link = Pattern.compile("href=\"(/product\\?id=\\d+)\"")
                .matcher(render("/category?keyword=轻便反光牵引绳", 200));
        assertThat(link.find()).isTrue();
        assertThat(render(link.group(1), 200)).contains("id=\"productImage\" src=\"/images/logo.png\"")
                .containsOnlyOnce("class=\"thumb-btn is-active\"");
    }

    @Test
    void distinguishesSoldOutUnavailableAndInvalidIds() throws Exception {
        assertThat(render("/product?id=8", 200)).contains("已售罄").doesNotContain("id=\"qty\"");
        for (int id : new int[]{12, 999999}) {
            assertThat(render("/product?id=" + id, 404)).contains("商品不存在或已下架")
                    .doesNotContain("productImage", "id=\"qty\"");
        }
        render("/product", 400);
        render("/product?id=abc", 400);
    }
}
