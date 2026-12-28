package org.csu.mypetstore.controller;

import org.csu.mypetstore.service.ProductDetailService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

// 真实 HTTP 请求覆盖容器的 ERROR 分派，模拟依赖只在测试中注入。
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:mysql://localhost:3306/MyPetStore")
class ErrorPageTest {
    @LocalServerPort int port;
    @MockitoBean ProductDetailService products;

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Accept", "text/html");
    }

    private void check(HttpClient client, HttpRequest.Builder builder, int code, String title) throws Exception {
        var page = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(code);
        assertThat(page.body()).contains(title, "返回商城首页", "href=\"/main\"", "/css/jpetstore.css")
                .doesNotContain("Whitelabel", "Exception", "trace-marker", "SELECT private_data", "org.csu.");
    }

    @Test
    void rendersSafeErrorPages() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            check(client, request("/login").POST(HttpRequest.BodyPublishers.noBody()), 403, "无权操作");
            check(client, request("/error?status=500&message=trace-marker"), 404, "页面或资源不存在");
            check(client, request("/product?id=trace-marker"), 400, "商品编号须为有效正整数");
            when(products.findById(9L)).thenThrow(new IllegalStateException("SELECT private_data"));
            check(client, request("/product?id=9&trace=true"), 500, "服务暂时不可用");
            check(client, request("/missing-trace-marker"), 404, "页面或资源不存在");
        }
    }
}
