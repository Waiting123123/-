package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.AdminAuthService;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
public class AdminSession implements WebMvcConfigurer, HandlerInterceptor {
    static final String ID = "adminId";
    static final String TOKEN = "adminCsrf";
    private final AdminAuthService auth;

    public AdminSession(AdminAuthService auth) {
        this.auth = auth;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/**")
                .excludePathPatterns("/css/**", "/images/**", "/favicon.ico", "/error");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        response.setHeader("Cache-Control", "no-store");
        var session = request.getSession(false);
        boolean login = request.getRequestURI().equals(request.getContextPath() + "/login");
        String name = null;
        if (session != null && session.getAttribute(ID) instanceof Long id) {
            name = auth.enabledName(id);
            if (name == null) {
                session.invalidate();
                session = null;
            }
        }
        if (!login && name == null) {
            response.sendRedirect(request.getContextPath() + "/login");
            return false;
        }
        if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())) {
            String expected = session == null ? null : (String) session.getAttribute(TOKEN);
            if (expected == null || !expected.equals(request.getParameter("_csrf"))) {
                response.sendError(403, "无权操作，请刷新页面后重试");
                return false;
            }
        }
        if (login && name != null) {
            response.sendRedirect(request.getContextPath() + "/main");
            return false;
        }
        if (session == null) session = request.getSession();
        if (session.getAttribute(TOKEN) == null) session.setAttribute(TOKEN, UUID.randomUUID().toString());
        request.setAttribute("adminName", name);
        return true;
    }
}
