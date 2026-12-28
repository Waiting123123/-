package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.OrderService;
import org.csu.mypetstore.admin.service.OrderService.Filter;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional(readOnly = true)
class OrderIT {
    @Autowired OrderService orders;
    @Autowired JdbcTemplate db;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("adminId", db.queryForObject("SELECT id FROM store_user WHERE username='admin'", Long.class));
    }

    private String render(String url, int statusCode) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().is(statusCode))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void exactOrderNumberAndStateAcrossUsers() throws Exception {
        for (var user : new String[]{"AL","BO"}) {
            String no = "DEMO-202611-" + user + "-01";
            var body = render("/orders?status=PENDING_PAYMENT&orderNo= " + no + " ", 200);
            assertThat(body).contains("查看详情", no, user.equals("AL") ? "alice" : "bob").doesNotContain("支付凭证");
            assertThat(render("/orders?status=PAID&orderNo="+no, 200)).contains("没有符合条件").doesNotContain("查看详情");
        }
        for (String no : new String[]{"DEMO-202611-AL-0", "DEMO-202611-AL-%", "DEMO-202611-AL-0_"}) {
            assertThat(render("/orders?orderNo="+no,200)).contains("没有符合条件").doesNotContain("查看详情");
        }
    }

    @Test
    void fiveStatesAndSnapshotDetails() throws Exception {
        String[] statuses = {"PENDING_PAYMENT","PAID","SHIPPED","COMPLETED","CANCELLED"};
        String[] events = {"未支付","支付时间","发货时间","完成时间","取消时间"};
        for (int i=0; i<statuses.length; i++) {
            String no = "DEMO-202611-AL-0" + (i+1);
            var result = orders.search(new Filter(no, statuses[i], 1, 10));
            assertThat(result.total()).isOne();
            long id = result.rows().getFirst().id();
            var detail = orders.detail(id);
            var o = detail.order();
            String html = render("/orders/"+id+"?status="+statuses[i]+"&pageSize=2&page=2",200);
            assertThat(html).contains(no, "alice", o.receiverName(), o.receiverAddress(), o.receiverPhone(),
                    "¥"+o.totalAmount(), events[i], "page=2", "pageSize=2", "status="+statuses[i])
                    .doesNotContain("修改状态","password_hash");
            for (String page : new String[]{html, render("/orders?orderNo=" + no, 200)}) {
                if (i == 1) assertThat(page).contains("确认发货", "/orders/" + id + "/ship");
                else assertThat(page).doesNotContain("确认发货", "/ship");
            }
            if (o.paidAt() == null) assertThat(html).contains("未支付").doesNotContain("支付凭证","MOCK");
            else assertThat(html).contains("MOCK",o.paymentNo());
            assertThat(detail.lines()).hasSizeGreaterThanOrEqualTo(2);
            for (var line : detail.lines()) {
                assertThat(html).contains(line.productNameSnapshot(),line.skuSnapshot(),line.coverImageSnapshot(),
                        "¥"+line.unitPrice(), "¥"+line.lineAmount());
            }
        }
    }

    @Test
    void pagingAndParameterErrors() throws Exception {
        var html = render("/orders?status=PAID&pageSize=1&page=-1",200);
        var link = Pattern.compile("href=\"([^\"]+)\">下一页").matcher(html);
        assertThat(link.find()).isTrue();
        var uri = URI.create(link.group(1).replace("&amp;","&"));
        assertThat(uri.getQuery()).contains("status=PAID","pageSize=1","page=2");
        mvc.perform(get(uri).session(session)).andExpect(status().isOk());
        var ids = db.queryForList("SELECT id FROM sales_order ORDER BY created_at DESC,id DESC LIMIT 10", Long.class);
        assertThat(orders.search(Filter.parse(Map.of())).rows()).extracting("id").containsExactlyElementsOf(ids);
        assertThat(render("/orders?page=999999",200)).contains("返回第一页");
        for (var path : new String[]{"?status=BAD","?status=","?pageSize=51","?pageSize=0","?page=bad",
                "?page=2147483648","?orderNo="+"a".repeat(41),"/abc"}) {
            assertThat(render("/orders"+path,400)).contains("返回订单管理");
        }
        assertThat(render("/orders/9223372036854775807",404)).contains("订单不存在");
    }

    @Test
    @Transactional
    void shipOnceAndPreserveSnapshots() throws Exception {
        String no = "DEMO-202611-AL-02";
        long id = orders.search(new Filter(no,"PAID",1,10)).rows().getFirst().id();
        var before = orders.detail(id);
        String url = "/orders/" + id + "/ship";
        session.setAttribute("adminCsrf", "test");
        mvc.perform(post(url).session(session).param("_csrf","test").param("from","detail")
                        .param("status","PAID").param("page","2").param("pageSize","5").param("orderNo",no))
                .andExpect(redirectedUrl("/orders/" + id + "?orderNo=" + no + "&status=PAID&page=2&pageSize=5"))
                .andExpect(flash().attribute("notice","发货成功，订单已更新为已发货。"));
        var after = orders.detail(id);
        assertThat(after.order().status()).isEqualTo("SHIPPED");
        assertThat(after.order().shippedAt()).isAfterOrEqualTo(before.order().paidAt());
        assertThat(after).usingRecursiveComparison().ignoringFields("order.status","order.shippedAt").isEqualTo(before);
        assertThat(render("/orders/" + id,200)).contains("已发货","发货时间").doesNotContain("确认发货");
        mvc.perform(post(url).session(session).param("_csrf","test"))
                .andExpect(redirectedUrl("/orders?orderNo=&status=ALL&page=1&pageSize=10"))
                .andExpect(flash().attribute("notice","该订单已处理，请勿重复发货。"));
        assertThat(orders.detail(id)).isEqualTo(after);
    }

    @Test
    @Transactional
    void disallowOtherStatesAndUnauthorizedRequests() throws Exception {
        for (int i : new int[]{1,3,4,5}) {
            long id = orders.search(new Filter("DEMO-202611-AL-0"+i,"ALL",1,10)).rows().getFirst().id();
            var before = orders.detail(id);
            assertThat(orders.ship(id)).isEqualTo(i == 1 || i == 5
                    ? OrderService.Shipment.NOT_PAID : OrderService.Shipment.ALREADY_HANDLED);
            assertThat(orders.detail(id)).isEqualTo(before);
        }
        assertThat(orders.ship(Long.MAX_VALUE)).isEqualTo(OrderService.Shipment.NOT_FOUND);
        long id = orders.search(new Filter("DEMO-202611-AL-02","PAID",1,10)).rows().getFirst().id();
        String path = "/orders/" + id + "/ship";
        mvc.perform(post(path)).andExpect(redirectedUrl("/login"));
        mvc.perform(post(path).session(session)).andExpect(status().isForbidden());
        mvc.perform(get(path).session(session)).andExpect(status().isMethodNotAllowed());
        var customer = new MockHttpSession();
        customer.setAttribute("adminId", db.queryForObject("SELECT id FROM store_user WHERE username='alice'", Long.class));
        customer.setAttribute("adminCsrf", "test");
        mvc.perform(post(path).session(customer).param("_csrf","test")).andExpect(redirectedUrl("/login"));
        assertThat(orders.detail(id).order().status()).isEqualTo("PAID");
    }

    @Test
    void protectsListAndDetails() throws Exception {
        long id = orders.search(new Filter("DEMO-202611-BO-01","ALL",1,10)).rows().getFirst().id();
        for (String path : new String[]{"/orders?orderNo=DEMO-202611-BO-01","/orders/"+id}) {
            mvc.perform(get(path)).andExpect(redirectedUrl("/login"));
            var customer = new MockHttpSession();
            customer.setAttribute("adminId",db.queryForObject("SELECT id FROM store_user WHERE username='alice'", Long.class));
            mvc.perform(get(path).session(customer)).andExpect(redirectedUrl("/login"));
            assertThat(customer.isInvalid()).isTrue();
        }
    }
}
