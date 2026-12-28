package org.csu.mypetstore.controller;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional(readOnly = true)
class OrderPageTest {
    @Autowired OrderService orders;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("customerId", 1L);
    }

    private String render(String path, int code) throws Exception {
        return mvc.perform(get(path).session(session)).andExpect(status().is(code))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void exactSearchAndOwnership() throws Exception {
        var html = render("/orders?orderNo= DEMO-202611-AL-01 &status=PENDING_PAYMENT", 200);
        assertThat(html).contains("查看详情", "DEMO-202611-AL-01").doesNotContain("DEMO-202611-AL-02");
        for (String query : new String[]{"DEMO-202611-AL-0", "DEMO-202611-AL-01&status=SHIPPED",
                "DEMO-202611-BO-01&userId=2"}) {
            assertThat(render("/orders?orderNo=" + query, 200)).contains("暂时没有相关订单").doesNotContain("查看详情");
        }
        var other = orders.list(2, "ALL", "DEMO-202611-BO-01", 1, 10).rows().getFirst().order();
        assertThat(render("/orders/" + other.getId(), 403)).doesNotContain(other.getOrderNo(), other.getReceiverPhone());
        assertThat(render("/orders/9223372036854775807", 403)).contains("无权查看该订单");
        session.setAttribute("customerId", 2L);
        assertThat(render("/orders/" + other.getId(), 200)).contains(other.getOrderNo());
    }

    @Test
    void allStatesAndHistoricalDetails() throws Exception {
        String[] states = {"PENDING_PAYMENT", "PAID", "SHIPPED", "COMPLETED", "CANCELLED"};
        String[] labels = {"待支付", "待发货", "已发货", "已完成", "已取消"};
        String[] events = {"应付", "支付凭证", "发货时间", "完成时间", "取消时间"};
        for (int i = 0; i < states.length; i++) {
            String no = "DEMO-202611-AL-0" + (i + 1);
            var receipt = orders.list(1, states[i], no, 1, 10).rows().getFirst();
            var o = receipt.order();
            var list = render("/orders?status=" + states[i] + "&orderNo=" + no, 200);
            assertThat(list).contains("查看详情");
            var html = render("/orders/" + o.getId(), 200);
            for (String page : new String[]{list, html}) {
                if ("SHIPPED".equals(states[i])) {
                    assertThat(page).contains("/orders/" + o.getId() + "/confirm-receipt", "确认收货");
                } else assertThat(page).doesNotContain("/confirm-receipt");
            }
            assertThat(html).contains(labels[i], events[i], o.getReceiverAddress(), "¥" + o.getTotalAmount())
                    .doesNotContain("物流追踪");
            if (i == 0) assertThat(html).contains("取消订单", "释放库存", "去付款");
            else assertThat(html).doesNotContain("取消订单", "去付款");
            if (o.getPaidAt() != null) assertThat(html).contains("教学模拟支付", o.getPaymentNo(), "已模拟支付");
            for (var line : receipt.lines()) {
                assertThat(html).contains(line.getSkuSnapshot(), line.getProductNameSnapshot(), "¥" + line.getLineAmount());
            }
        }
    }

    @Test
    void pagingAndBadParameters() throws Exception {
        var first = render("/orders?pageSize=1&page=-2", 200);
        var next = render("/orders?pageSize=1&page=2", 200);
        assertThat(first).contains("下一页", "pageSize=1", "第 1 /");
        assertThat(next).contains("上一页", "第 2 /").isNotEqualTo(first);
        assertThat(render("/orders?page=99999", 200)).contains("返回第一页");
        for (String query : new String[]{"status=BAD", "page=abc", "page=2147483648", "pageSize=51",
                "pageSize=0", "pageSize=x", "orderNo=" + "A".repeat(41)}) {
            assertThat(render("/orders?" + query, 400)).contains("返回我的订单");
        }
        mvc.perform(get("/orders/1")).andExpect(redirectedUrl("/login?returnTo=/orders"));
    }
}
