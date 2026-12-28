package org.csu.mypetstore.controller;

import org.csu.mypetstore.mapper.ProductMapper;
import org.csu.mypetstore.service.OrderService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional
class PaymentTest {
    @Autowired OrderService orders;
    @Autowired ProductMapper products;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();
    long id;
    String url;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("customerId", 1L);
        session.setAttribute("csrfToken", "test");
        id = orders.list(1, "ALL", "DEMO-202611-AL-01", 1, 10).rows().getFirst().order().getId();
        url = "/orders/" + id + "/payment";
    }

    private String submit(String outcome) throws Exception {
        mvc.perform(post(url).session(session).param("_csrf", "test").param("outcome", outcome)
                        .param("amount", "0.01").param("paymentNo", "fake"))
                .andExpect(redirectedUrl("/orders/" + id));
        return mvc.perform(get("/orders/" + id).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void failureRetryAndDuplicateKeepSnapshot() throws Exception {
        var receipt = orders.receipt(1, id);
        var total = receipt.order().getTotalAmount();
        var p = products.selectById(receipt.lines().getFirst().getProductId());
        p.setPrice(p.getPrice().add(BigDecimal.ONE));
        p.setStatus("DRAFT");
        products.updateById(p);
        assertThat(mvc.perform(get("/orders").session(session)).andReturn().getResponse().getContentAsString())
                .contains(url, "去付款");
        assertThat(mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString())
                .contains("教学模拟支付，不涉及真实资金", "模拟支付失败", "模拟支付成功", "¥" + total);
        assertThat(submit("FAILURE")).contains("模拟支付失败", "去付款", "取消订单");
        var failed = orders.receipt(1, id).order();
        assertThat(failed.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(failed.getPaymentNo()).isNull();
        assertThat(failed.getPaymentMethod()).isNull();
        assertThat(failed.getPaidAt()).isNull();
        assertThat(submit("SUCCESS")).contains("待发货", "支付凭证", "支付时间").doesNotContain("去付款", "取消订单");
        var paid = orders.receipt(1, id).order();
        assertThat(paid.getStatus()).isEqualTo("PAID");
        assertThat(paid.getTotalAmount()).isEqualByComparingTo(total);
        assertThat(paid.getPaymentMethod()).isEqualTo("MOCK");
        assertThat(paid.getPaymentNo()).matches("MOCK[0-9a-f]{32}");
        assertThat(paid.getPaidAt()).isNotNull();
        assertThat(submit("SUCCESS")).contains("无需重复操作", paid.getPaymentNo());
        var again = orders.receipt(1, id).order();
        assertThat(again.getPaymentNo()).isEqualTo(paid.getPaymentNo());
        assertThat(again.getPaidAt()).isEqualTo(paid.getPaidAt());
        assertThat(products.selectById(p.getId()).getStock()).isEqualTo(p.getStock());
        mvc.perform(get(url).session(session)).andExpect(redirectedUrl("/orders/" + id));
    }

    @Test
    void accessAndInvalidState() throws Exception {
        mvc.perform(get(url)).andExpect(redirectedUrl("/login?returnTo=/orders"));
        mvc.perform(post(url).session(session).param("outcome", "SUCCESS")).andExpect(status().isForbidden());
        mvc.perform(post(url).session(session).param("_csrf", "test").param("outcome", "OTHER"))
                .andExpect(status().isBadRequest());
        session.setAttribute("customerId", 2L);
        mvc.perform(get(url).session(session)).andExpect(status().isForbidden());
        mvc.perform(post(url).session(session).param("_csrf", "test").param("outcome", "SUCCESS")
                .param("userId", "1")).andExpect(status().isForbidden());
        assertThat(orders.receipt(1, id).order().getStatus()).isEqualTo("PENDING_PAYMENT");
        session.setAttribute("customerId", 1L);
        orders.cancel(1, id);
        assertThat(submit("SUCCESS")).contains("不允许支付", "已取消");
        assertThat(orders.receipt(1, id).order().getPaymentNo()).isNull();
    }
}
