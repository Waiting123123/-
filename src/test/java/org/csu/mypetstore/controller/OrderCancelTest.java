package org.csu.mypetstore.controller;

import org.csu.mypetstore.mapper.ProductMapper;
import org.csu.mypetstore.service.OrderService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional
class OrderCancelTest extends CustomerSessionFixture {
    @Autowired OrderService orders;
    @Autowired ProductMapper products;
    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        signInAs(1L);
        session.setAttribute("csrfToken", "test");
    }

    private long id(int suffix) {
        return orders.list(1, "ALL", "DEMO-202611-AL-0" + suffix, 1, 10)
                .rows().getFirst().order().getId();
    }

    @Test
    void cancelFromListAndRetry() throws Exception {
        long id = id(1);
        String url = "/orders/" + id;
        String html = mvc.perform(get("/orders?orderNo=DEMO-202611-AL-01").session(session))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains(url + "/cancel", "关闭订单并释放库存");
        var row = orders.receipt(1, id).lines().getFirst();
        var before = products.selectById(row.getProductId());
        mvc.perform(post(url + "/cancel").session(session).param("_csrf", "test"))
                .andExpect(redirectedUrl(url)).andExpect(flash().attribute("notice", "订单已取消，库存已释放。"));
        var cancelled = orders.receipt(1, id).order();
        assertThat(cancelled.getCancelledAt()).isNotNull();
        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
        assertThat(mvc.perform(get(url).session(session)).andReturn().getResponse().getContentAsString())
                .contains("取消时间", "已取消").doesNotContain("取消订单");
        mvc.perform(post(url + "/cancel").session(session).param("_csrf", "test"))
                .andExpect(flash().attribute("notice", "该订单已取消，无需重复操作。"));
        assertThat(orders.receipt(1, id).order().getCancelledAt()).isEqualTo(cancelled.getCancelledAt());
        var after = products.selectById(row.getProductId());
        assertThat(after.getStock()).isEqualTo(before.getStock() + row.getQuantity());
        assertThat(after.getVersion()).isEqualTo(before.getVersion() + 1);
    }

    @Test
    void stockLimitReturnsConflictInsteadOfSystemError() throws Exception {
        long id = id(1);
        long productId = orders.receipt(1, id).lines().getFirst().getProductId();
        var product = products.selectById(productId);
        product.setStock(Integer.MAX_VALUE);
        products.updateById(product);
        var html = mvc.perform(post("/orders/" + id + "/cancel").session(session).param("_csrf", "test"))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("订单未取消").doesNotContain("SQLException");
    }

    @Test
    void rejectsInvalidAccessAndPaidStates() throws Exception {
        long id = id(1);
        String url = "/orders/" + id + "/cancel";
        mvc.perform(post(url)).andExpect(redirectedUrl("/login?returnTo=/orders"));
        mvc.perform(post(url).session(session)).andExpect(status().isForbidden());
        signInAs(2L);
        mvc.perform(post(url).session(session).param("_csrf", "test").param("userId", "1"))
                .andExpect(status().isForbidden());
        assertThat(orders.receipt(1, id).order().getStatus()).isEqualTo("PENDING_PAYMENT");
        for (int i = 2; i <= 4; i++) {
            long key = id(i);
            assertThat(orders.cancel(1, key)).isEqualTo(OrderService.CancelResult.NOT_PENDING);
            assertThat(orders.receipt(1, key).order().getCancelledAt()).isNull();
        }
    }
}
