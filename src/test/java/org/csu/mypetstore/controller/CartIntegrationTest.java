package org.csu.mypetstore.controller;

import org.csu.mypetstore.entity.CartItem;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.mapper.CartItemMapper;
import org.csu.mypetstore.mapper.ProductMapper;
import org.csu.mypetstore.service.CartService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@Transactional
class CartIntegrationTest extends CustomerSessionFixture {
    @Autowired CartService carts;
    @Autowired CartItemMapper items;
    @Autowired ProductMapper products;
    MockMvc mvc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        signInAs(1L);
        session.setAttribute("csrfToken", "test");
    }

    private void emptyForTest() {
        for (var line : carts.read(1).lines()) {
            var item = line.item();
            carts.remove(1, item.getId(), item.getVersion());
        }
    }

    @Test
    void addMergeUpdateRemove() throws Exception {
        emptyForTest();
        int stock = products.selectById(4L).getStock();
        for (String quantity : new String[]{"1", "2"}) {
            mvc.perform(post("/cart/add").session(session).param("_csrf", "test")
                    .param("productId", "4").param("quantity", quantity).param("userId", "2"))
                    .andExpect(redirectedUrl("/cart"));
        }
        var cart = carts.read(1);
        assertThat(cart.lines()).hasSize(1);
        assertThat(cart.total()).isEqualByComparingTo("149.70");
        var item = cart.lines().getFirst().item();
        assertThat(item.getVersion()).isEqualTo(1L);
        String html = mvc.perform(get("/cart").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("¥149.70", "犬用出行套装", "/cart/remove", "/cart/update");
        for (String page : new String[]{"/main", "/category", "/product?id=4"}) {
            assertThat(mvc.perform(get(page).session(session)).andReturn().getResponse().getContentAsString())
                    .contains("购物车</span><b>3</b>");
        }
        mvc.perform(post("/cart/update").session(session).param("_csrf", "test")
                .param("id", item.getId().toString()).param("version", "1").param("quantity", "2"))
                .andExpect(redirectedUrl("/cart"));
        assertThat(carts.read(1).total()).isEqualByComparingTo("99.80");
        mvc.perform(post("/cart/remove").session(session).param("_csrf", "test")
                .param("id", item.getId().toString()).param("version", "2")).andExpect(redirectedUrl("/cart"));
        assertThat(mvc.perform(get("/cart").session(session)).andReturn().getResponse().getContentAsString())
                .contains("购物车还是空的");
        assertThat(products.selectById(4L).getStock()).isEqualTo(stock);
    }

    @Test
    void rejectsCrossAccountAndStaleWrites() throws Exception {
        emptyForTest();
        carts.add(1, 4, 1);
        var row = carts.read(1).lines().getFirst().item();
        signInAs(2L);
        mvc.perform(post("/cart/update").session(session).param("_csrf", "test").param("userId", "1")
                .param("id", row.getId().toString()).param("version", "0").param("quantity", "2"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/cart/remove").session(session).param("_csrf", "test")
                .param("id", row.getId().toString()).param("version", "0")).andExpect(status().isForbidden());
        carts.update(1, row.getId(), 0, 2);
        assertThatThrownBy(() -> carts.remove(1, row.getId(), 0)).hasMessageContaining("刷新");
        assertThatThrownBy(() -> carts.update(1, row.getId(), 0, 3)).hasMessageContaining("刷新");
        assertThat(carts.count(1)).isEqualTo(2);
    }

    @Test
    void keepsInvalidLinesOutOfAmount() throws Exception {
        emptyForTest();
        for (long id : new long[]{8, 12, 6}) {
            CartItem row = new CartItem();
            row.setUserId(1L);
            row.setProductId(id);
            row.setQuantity(2);
            items.insert(row);
        }
        assertThat(carts.count(1)).isEqualTo(6);
        assertThat(carts.read(1).total()).isZero();
        assertThat(mvc.perform(get("/cart").session(session)).andReturn().getResponse().getContentAsString())
                .contains("售罄", "已下架", "库存不足", "¥0.00", "不计入");
    }

    @Test
    void fullCartStillAcceptsExistingProduct() {
        emptyForTest();
        var available = products.selectList(com.baomidou.mybatisplus.core.toolkit.Wrappers.<Product>lambdaQuery()
                .eq(Product::getStatus, "ON_SALE")
                .gt(Product::getStock, 1)
                .orderByAsc(Product::getId).last("LIMIT 21"));
        assertThat(available).hasSize(21);
        for (var product : available.subList(0, 20)) carts.add(1, product.getId(), 1);
        carts.add(1, available.getFirst().getId(), 1);
        assertThatThrownBy(() -> carts.add(1, available.getLast().getId(), 1)).hasMessageContaining("20");
        assertThat(carts.read(1).lines()).hasSize(20);
        assertThat(carts.count(1)).isEqualTo(21);
    }

    @Test
    void invalidQuantitiesNeverCreateRows() throws Exception {
        emptyForTest();
        for (String quantity : new String[]{"0", "-1", "100", "1.5"}) {
            var result = mvc.perform(post("/cart/add").session(session).param("_csrf", "test")
                    .param("productId", "16").param("quantity", quantity));
            if ("1.5".equals(quantity)) result.andExpect(status().isBadRequest());
            else result.andExpect(redirectedUrl("/cart")).andExpect(flash().attributeExists("warning"));
            assertThat(carts.read(1).lines()).isEmpty();
        }
    }

    @Test
    void checksLimitsAndAccess() throws Exception {
        mvc.perform(get("/cart")).andExpect(redirectedUrl("/login?returnTo=/cart"));
        mvc.perform(post("/cart/add").session(session)).andExpect(status().isForbidden());
        emptyForTest();
        carts.add(1, 16, 99);
        assertThatThrownBy(() -> carts.add(1, 16, 1)).hasMessageContaining("99");
        assertThatThrownBy(() -> carts.add(1, 6, 2)).hasMessageContaining("库存不足");
        assertThatThrownBy(() -> carts.add(1, 4, 0)).isInstanceOf(CartService.Rejected.class);
        assertThatThrownBy(() -> carts.add(1, 12, 1)).hasMessageContaining("下架");
        assertThat(carts.count(1)).isEqualTo(99);
    }
    private String checkout() throws Exception {
        var result = mvc.perform(get("/checkout").session(session)).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("犬用出行套装", "¥49.90");
        return (String) result.getModelAndView().getModel().get("confirmation");
    }

    private org.springframework.test.web.servlet.ResultActions verify(String token, String address) throws Exception {
        return mvc.perform(post("/checkout").session(session).param("_csrf", "test")
                .param("confirmation", token).param("recipient", " 张三 ").param("phone", "0731-12345678")
                .param("address", address).param("total", "0.01").param("userId", "2"));
    }

    @Test
    void checkoutValidatesShippingAndUsesDatabaseTotal() throws Exception {
        emptyForTest();
        carts.add(1, 4, 2);
        carts.add(1, 16, 1);
        var before = carts.read(1);
        int stock = products.selectById(4L).getStock();
        for (String address : new String[]{"  ", "路".repeat(256)}) {
            verify(checkout(), address).andExpect(model().attributeExists("warning"))
                    .andExpect(model().attributeDoesNotExist("verified"));
        }
        var html = verify(checkout(), " 长沙市岳麓区 ").andExpect(model().attribute("verified", true))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("¥99.80", "¥" + before.total(), "张三", "长沙市岳麓区").doesNotContain("¥0.01");
        assertThat(carts.count(1)).isEqualTo(3);
        assertThat(products.selectById(4L).getStock()).isEqualTo(stock);
    }

    @Test
    void rejectsChangedPriceVersionAndExpiredConfirmation() throws Exception {
        emptyForTest();
        carts.add(1, 4, 1);
        String old = checkout();
        checkout();
        verify(old, "长沙").andExpect(model().attributeExists("warning"));
        String token = checkout();
        var item = carts.read(1).lines().getFirst().item();
        carts.update(1, item.getId(), item.getVersion(), 1);
        verify(token, "长沙").andExpect(model().attributeExists("warning"));
        token = checkout();
        Product patch = new Product();
        patch.setId(4L);
        patch.setPrice(new java.math.BigDecimal("50.10"));
        products.updateById(patch);
        var html = verify(token, "长沙").andExpect(model().attributeDoesNotExist("verified"))
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("重新确认", "¥50.10", "长沙");
    }

    @Test
    void blocksEmptyInvalidGuestAndUnprotectedCheckout() throws Exception {
        mvc.perform(get("/checkout")).andExpect(redirectedUrl("/login?returnTo=/cart"));
        mvc.perform(post("/checkout").session(session)).andExpect(status().isForbidden());
        emptyForTest();
        mvc.perform(get("/checkout").session(session)).andExpect(redirectedUrl("/cart"));
        carts.add(1, 4, 1);
        String token = checkout();
        Product patch = new Product();
        patch.setId(4L);
        patch.setStock(0);
        products.updateById(patch);
        verify(token, "长沙").andExpect(redirectedUrl("/cart"));
        mvc.perform(get("/checkout").session(session)).andExpect(redirectedUrl("/cart"));
        assertThat(carts.count(1)).isEqualTo(1);
    }

    @Test
    void excessiveAmountBlocksCheckoutBeforeSubmission() throws Exception {
        emptyForTest();
        carts.add(1, 4, 2);
        Product patch = new Product();
        patch.setId(4L);
        patch.setPrice(new java.math.BigDecimal("5000000000.00"));
        products.updateById(patch);
        String html = mvc.perform(get("/cart").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("订单金额超出上限").doesNotContain("去结算");
        mvc.perform(get("/checkout").session(session)).andExpect(redirectedUrl("/cart"));
        assertThat(carts.count(1)).isEqualTo(2);
    }

    @Test
    void placesWholeCartAndRestrictsReceipt() throws Exception {
        emptyForTest();
        carts.add(1, 4, 2);
        carts.add(1, 16, 1);
        var cart = carts.read(1);
        String token = checkout();
        var request = post("/checkout").session(session).param("_csrf", "test")
                .param("confirmation", token).param("action", "place").param("total", "0.01")
                .param("recipient", " 张三 ").param("phone", "123").param("address", "长沙<script>alert(1)</script>");
        String url = mvc.perform(request).andExpect(redirectedUrlPattern("/orders/*"))
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(carts.count(1)).isZero();
        for (var line : cart.lines()) {
            var current = products.selectById(line.product().getId());
            assertThat(current.getStock()).isEqualTo(line.product().getStock() - line.item().getQuantity());
            assertThat(current.getVersion()).isEqualTo(line.product().getVersion() + 1);
        }
        var html = mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("待支付", "¥" + cart.total(), "张三", "长沙");
        assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;").doesNotContain("<script>alert(1)</script>");
        for (var line : cart.lines()) assertThat(html).contains(line.product().getSku(), "¥" + line.subtotal());
        signInAs(2L);
        mvc.perform(get(url).session(session)).andExpect(status().isForbidden());
    }
}
