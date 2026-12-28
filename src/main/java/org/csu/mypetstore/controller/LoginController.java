package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.csu.mypetstore.service.CustomerAuthService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.view.RedirectView;

import java.net.URI;
import java.util.Set;

@Controller
public class LoginController {
    private final CustomerAuthService auth;

    public LoginController(CustomerAuthService auth) {
        this.auth = auth;
    }

    @GetMapping("/login")
    public String form(@RequestParam(defaultValue = "/main") String returnTo, Model model) {
        model.addAttribute("returnTo", safeTarget(returnTo));
        return "SignonForm";
    }

    @PostMapping("/login")
    public Object login(@RequestParam(defaultValue = "") String username,
                        @RequestParam(defaultValue = "") String password,
                        @RequestParam(defaultValue = "/main") String returnTo,
                        HttpServletRequest request, Model model) {
        var login = auth.authenticate(username, password);
        if (login.isEmpty()) {
            model.addAttribute("username", username.strip());
            model.addAttribute("loginError", "账号或密码错误，或账号不可用");
            return form(returnTo, model);
        }
        request.getSession().invalidate();
        var session = request.getSession(true);
        session.setAttribute(CustomerSession.USER_ID, login.get().id());
        session.setAttribute(CustomerSession.VERSION, login.get().updatedAt());
        session.setAttribute(CustomerSession.TOKEN, java.util.UUID.randomUUID().toString());
        RedirectView redirect = new RedirectView(safeTarget(returnTo), true);
        redirect.setExposeModelAttributes(false);
        return redirect;
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request) {
        request.getSession().invalidate();
        return "redirect:/main";
    }

    private String safeTarget(String target) {
        try {
            URI uri = URI.create(target);
            if (target.startsWith("/") && !target.startsWith("//") && uri.getRawAuthority() == null
                    && Set.of("/main", "/category", "/product", "/cart", "/orders", "/profile", "/profile/password")
                    .contains(uri.getRawPath())) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // 无效地址回到商城首页。
        }
        return "/main";
    }
}
