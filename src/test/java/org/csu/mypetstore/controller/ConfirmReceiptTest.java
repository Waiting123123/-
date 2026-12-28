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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional
class ConfirmReceiptTest {
    @Autowired OrderService orders;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("customerId", 1L);
        session.setAttribute("csrfToken", "test");
    }

    private long id(int suffix) {
        return orders.list(1, "ALL", "DEMO-202611-AL-0" + suffix, 1, 10)
                .rows().getFirst().order().getId();
    }

    @Test
    void completeOnceAndRetainPaymentAndShipment() throws Exception {
        long id = id(3);
        var before = orders.receipt(1, id);
        String url = "/orders/" + id;
        mvc.perform(post(url + "/confirm-receipt").session(session).param("_csrf","test"))
                .andExpect(redirectedUrl(url)).andExpect(flash().attribute("notice", "确认收货成功，订单已完成。"));
        var after = orders.receipt(1, id);
        assertThat(after.order().getStatus()).isEqualTo("COMPLETED");
        assertThat(after.order().getCompletedAt()).isAfterOrEqualTo(before.order().getShippedAt());
        assertThat(after).usingRecursiveComparison().ignoringFields("order.status", "order.completedAt").isEqualTo(before);
        assertThat(mvc.perform(get(url).session(session)).andReturn().getResponse().getContentAsString())
                .contains("已完成", "完成时间").doesNotContain("/confirm-receipt");
        mvc.perform(post(url + "/confirm-receipt").session(session).param("_csrf","test"))
                .andExpect(flash().attribute("notice", "订单已完成，无需重复确认收货。"));
        assertThat(orders.receipt(1, id).order().getCompletedAt()).isEqualTo(after.order().getCompletedAt());
    }

    @Test
    void requireOwnerAndToken() throws Exception {
        long id = id(3);
        String url = "/orders/" + id + "/confirm-receipt";
        mvc.perform(post(url)).andExpect(redirectedUrl("/login?returnTo=/orders"));
        mvc.perform(post(url).session(session)).andExpect(status().isForbidden());
        mvc.perform(get(url).session(session)).andExpect(status().isMethodNotAllowed());
        session.setAttribute("customerId", 2L);
        mvc.perform(post(url).session(session).param("_csrf","test").param("userId","1"))
                .andExpect(status().isForbidden());
        assertThat(orders.receipt(1, id).order().getStatus()).isEqualTo("SHIPPED");
        assertThat(orders.confirmReceipt(1, Long.MAX_VALUE)).isEqualTo(OrderService.ReceiptResult.FORBIDDEN);
    }

    @Test
    void leaveOtherStatesUntouched() {
        for (int suffix : new int[]{1,2,4,5}) {
            long id = id(suffix);
            var before = orders.receipt(1, id);
            assertThat(orders.confirmReceipt(1, id)).isEqualTo(suffix == 4
                    ? OrderService.ReceiptResult.ALREADY_COMPLETED : OrderService.ReceiptResult.NOT_SHIPPED);
            assertThat(orders.receipt(1, id)).usingRecursiveComparison().isEqualTo(before);
        }
    }
}
