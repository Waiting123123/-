package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.service.CustomerAuthService;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.UUID;
import java.time.LocalDateTime;
import java.util.Optional;

@Configuration(proxyBeanMethods = false)
public class CustomerSession implements WebMvcConfigurer, HandlerInterceptor {
    static final String USER_ID = "customerId";
    static final String VERSION = "customerVersion";
    static final String TOKEN = "csrfToken";
    private final CustomerAuthService auth;

    public CustomerSession(CustomerAuthService auth) {
        this.auth = auth;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/main", "/category", "/product", "/login",
                "/logout", "/profile", "/profile/password", "/demo/user", "/demo/user/page",
                "/checkout", "/orders", "/orders/**", "/cart", "/cart/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws java.io.IOException {
        response.setHeader("Cache-Control", "no-store");
        var session = request.getSession(false);
        String path = request.getRequestURI().substring(request.getContextPath().length());


        if (!"/logout".equals(path) && session != null && session.getAttribute(USER_ID) instanceof Long id) {
            var name = session.getAttribute(VERSION) instanceof LocalDateTime version
                    ? auth.displayName(id, version) : Optional.<String>empty();
            if (name.isEmpty()) {
                session.invalidate();
                session = null;
            } else {
                request.setAttribute("customerName", name.get());
            }
        }
        if (request.getAttribute("customerName") == null && path.matches("/(orders|cart|checkout|profile|demo/user)(/.*)?")) {
            String target = "/login";
            if (path.startsWith("/cart") || path.equals("/checkout")) target += "?returnTo=/cart";
            if (path.startsWith("/orders")) target += "?returnTo=/orders";
            if (path.equals("/profile") || path.equals("/profile/password")) target += "?returnTo=" + path;
            response.sendRedirect(request.getContextPath() + target);
            return false;
        }
        if ("POST".equals(request.getMethod())) {
            String token = session == null ? null : (String) session.getAttribute(TOKEN);
            if (token == null || !token.equals(request.getParameter("_csrf"))) {
                response.sendError(403);
                return false;
            }
        }
        if ("/login".equals(path) || request.getAttribute("customerName") != null) {
            if (session == null) session = request.getSession();
            if (session.getAttribute(TOKEN) == null) session.setAttribute(TOKEN, UUID.randomUUID().toString());
        }
        String query = request.getQueryString();
        request.setAttribute("returnPath", path + (query == null ? "" : "?" + query));
        return true;
    }
}
