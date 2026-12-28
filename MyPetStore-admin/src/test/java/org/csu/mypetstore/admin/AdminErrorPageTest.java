package org.csu.mypetstore.admin;

import org.csu.mypetstore.admin.service.AdminAuthService;
import org.csu.mypetstore.admin.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

// 真实 HTTP 请求覆盖容器的 ERROR 分派，模拟依赖只在测试中注入。
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:mysql://localhost:3306/MyPetStore")
class AdminErrorPageTest {
    @LocalServerPort int port;
    @MockitoBean AdminAuthService auth;
    @MockitoBean OrderService orders;

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", "text/html");
    }

    private void check(HttpClient client, HttpRequest.Builder builder, int code, String title) throws Exception {
        var page = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(code);
        assertThat(page.body()).contains(title, "返回控制台", "href=\"/main\"", "/css/admin.css")
                .doesNotContain("Whitelabel", "Exception", "trace-marker", "SELECT private_data", "org.csu.");
    }

    @Test
    void rendersSafeErrorPages() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            check(client, request("/login").POST(HttpRequest.BodyPublishers.noBody()), 403, "无权操作");
            check(client, request("/error?status=500&message=trace-marker"), 404, "页面或资源不存在");
            when(auth.authenticate("test", "test")).thenReturn(Optional.of(7L));
            when(auth.enabledName(7L)).thenReturn("test");
            var login = client.send(request("/login").build(), HttpResponse.BodyHandlers.ofString());
            var token = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(login.body());
            assertThat(token.find()).isTrue();
            var post = request("/login").header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("username=test&password=test&_csrf=" + token.group(1)));
            assertThat(client.send(post.build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(302);
            var badId = client.send(request("/orders/abc").build(), HttpResponse.BodyHandlers.ofString());
            assertThat(badId.statusCode()).isEqualTo(400);
            assertThat(badId.body()).contains("订单编号须为有效整数", "返回订单管理");
            when(orders.detail(9L)).thenThrow(new IllegalStateException("SELECT private_data"));
            check(client, request("/orders/9?trace=true"), 500, "服务暂时不可用");
            check(client, request("/missing-trace-marker"), 404, "页面或资源不存在");
        }
    }
}
