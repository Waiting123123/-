package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.csu.mypetstore.admin.service.AdminAuthService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Controller
public class AdminController {
    private final AdminAuthService auth;

    public AdminController(AdminAuthService auth) {
        this.auth = auth;
    }

    @GetMapping("/login")
    public String form() {
        return "login";
    }

    @PostMapping("/login")
    public String login(@RequestParam(defaultValue = "") String username,
                        @RequestParam(defaultValue = "") String password,
                        HttpServletRequest request, Model model) {
        var id = auth.authenticate(username, password);
        if (id.isEmpty()) {
            model.addAttribute("username", username.strip());
            model.addAttribute("loginError", "账号或密码错误，或账号不可用");
            return "login";
        }
        request.getSession().invalidate();
        var session = request.getSession(true);
        session.setAttribute(AdminSession.ID, id.get());
        session.setAttribute(AdminSession.TOKEN, UUID.randomUUID().toString());
        return "redirect:/main";
    }

    @GetMapping({"/", "/main"})
    public String dashboard(@RequestAttribute String adminName, Model model) {
        model.addAttribute("adminName", adminName);
        return "main";
    }

    @PostMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/login";
    }
}
