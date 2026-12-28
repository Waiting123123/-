package org.csu.mypetstore.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

// 两个真实进程和本测试必须连接同一个专用教学库副本。测试会提交订单和补货。
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "STOCK_RACE_TEST", matches = "true")
class InventoryRaceIT {
    private static final String USER = "http://127.0.0.1:18080";
    private static final String ADMIN = "http://127.0.0.1:18081";
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;

    private HttpRequest post(String url, String form) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
    }

    private String get(HttpClient client, String url) throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    private String field(String html, String name) {
        var match = Pattern.compile("name=\"" + name + "\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertThat(match.find()).as("表单字段 %s", name).isTrue();
        return match.group(1);
    }

    private String login(HttpClient client, String base, String username) throws Exception {
        String csrf = field(get(client, base + "/login"), "_csrf");
        String password = URLEncoder.encode(System.getenv("STOCK_DEMO_PASSWORD"), StandardCharsets.UTF_8);
        var result = client.send(post(base + "/login", "_csrf=" + csrf + "&username=" + username
                + "&password=" + password), HttpResponse.BodyHandlers.ofString());
        assertThat(result.uri().getPath()).isEqualTo("/main");
        return field(result.body(), "_csrf");
    }

    private long count(String sql) {
        return db.queryForObject(sql, Long.class);
    }

    @Test
    void purchaseAndRestockThroughBothServers() throws Exception {
        assertThat(db.queryForObject("SELECT DATABASE()", String.class)).matches("mp_stock_test_[a-z0-9]+");
        String marker = "Stock-" + UUID.randomUUID();
        db.update("DELETE FROM cart_item WHERE user_id=1");
        db.update("UPDATE product SET name=?, stock=10, version=0 WHERE id=1", marker);
        long initialOrders = count("SELECT COUNT(*) FROM sales_order WHERE user_id=1");
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            String userToken = login(client, USER, "alice");
            String adminToken = login(client, ADMIN, "admin");
            assertThat(get(client, USER + "/product?id=1")).contains(marker);
            assertThat(get(client, ADMIN + "/inventory?keyword=" + marker)).contains("/inventory/1/restock");
            var cart = client.send(post(USER + "/cart/add", "_csrf=" + userToken + "&productId=1&quantity=2"),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(cart.body()).contains(marker);
            String confirmation = field(get(client, USER + "/checkout"), "confirmation");
            var buy = post(USER + "/checkout", "_csrf=" + userToken + "&action=place&confirmation="
                    + confirmation + "&recipient=Test&phone=12345&address=Test");
            var add = post(ADMIN + "/inventory/1/restock", "_csrf=" + adminToken + "&quantity=3");

            // 用第三个事务作闸门，观察两个业务事务同时等待同一行后才放行。
            record Requests(java.util.concurrent.CompletableFuture<HttpResponse<String>> checkout,
                            java.util.concurrent.CompletableFuture<HttpResponse<String>> restock) {}
            var requests = tx.execute(status -> {
                assertThat(count("SELECT stock FROM product WHERE id=1 FOR UPDATE")).isEqualTo(10);
                var pending = new Requests(client.sendAsync(buy, HttpResponse.BodyHandlers.ofString()),
                        client.sendAsync(add, HttpResponse.BodyHandlers.ofString()));
                long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (System.nanoTime() < deadline) {
                    long waits = count("""
                            SELECT COUNT(DISTINCT w.REQUESTING_ENGINE_TRANSACTION_ID)
                            FROM performance_schema.data_lock_waits w
                            JOIN performance_schema.data_locks l ON l.ENGINE_LOCK_ID=w.BLOCKING_ENGINE_LOCK_ID
                            WHERE l.OBJECT_SCHEMA=DATABASE() AND l.OBJECT_NAME='product'
                              AND l.INDEX_NAME='PRIMARY' AND l.LOCK_DATA='1'
                            """);
                    if (waits >= 2) {
                        System.out.println("Concurrent product lock waiters: " + waits);
                        return pending;
                    }
                    java.util.concurrent.locks.LockSupport.parkNanos(50_000_000L);
                }
                throw new AssertionError("未同时观察到两个库存写事务");
            });
            var order = requests.checkout().join();
            assertThat(order.uri().getPath()).matches("/orders/[0-9]+");
            assertThat(order.body()).contains(marker);
            assertThat(requests.restock().join().body()).contains("已补货 3 件");
            assertThat(count("SELECT COUNT(*) FROM sales_order WHERE user_id=1")).isEqualTo(initialOrders + 1);
            assertThat(count("SELECT SUM(quantity) FROM sales_order_item WHERE order_id="
                    + Long.parseLong(order.uri().getPath().substring(8)) + " AND product_id=1")).isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM cart_item WHERE user_id=1")).isZero();
            assertThat(count("SELECT stock FROM product WHERE id=1")).isEqualTo(11);
            assertThat(count("SELECT version FROM product WHERE id=1")).isEqualTo(2);
            assertThat(get(client, USER + "/product?id=1")).contains("库存 11 件");
        }
    }
}
