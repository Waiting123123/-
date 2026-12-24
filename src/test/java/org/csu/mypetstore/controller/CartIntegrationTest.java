package org.csu.mypetstore.controller;

import org.csu.mypetstore.entity.CartItem;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.mapper.CartItemMapper;
import org.csu.mypetstore.mapper.ProductMapper;
import org.csu.mypetstore.service.CartService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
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
class CartIntegrationTest {
    @Autowired CartService carts;
    @Autowired CartItemMapper items;
    @Autowired ProductMapper products;
    MockMvc mvc;
    MockHttpSession session = new MockHttpSession();

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        session.setAttribute("customerId", 1L);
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
        session.setAttribute("customerId", 2L);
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
}
