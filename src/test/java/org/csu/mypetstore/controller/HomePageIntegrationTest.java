package org.csu.mypetstore.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional(readOnly = true)
class HomePageIntegrationTest {
    @Test
    void rendersTeachingCatalog(@Autowired WebApplicationContext context) throws Exception {
        String html = MockMvcBuilders.webAppContextSetup(context).build().perform(get("/main"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/category?categoryId=102\"", "新品上架", "精选推荐")
                .doesNotContain("本周热卖", "暂无上架商品", "?sku=");
        assertThat(html.split("¥", -1)).hasSize(8);
        assertThat(html.split("class=\"recommend-media\"", -1)).hasSize(5);
    }
}
