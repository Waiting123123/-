package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.csu.mypetstore.service.CartService;
import org.csu.mypetstore.service.CustomerAuthService;
import org.csu.mypetstore.service.CustomerAuthService.PasswordResult;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.Set;

@Controller
@RequestMapping("/profile/password")
public class PasswordController {
    private static final Set<String> FIELDS = Set.of("_csrf", "currentPassword", "newPassword", "confirmPassword");
    private final CustomerAuthService auth;
    private final CartService carts;

    public PasswordController(CustomerAuthService auth, CartService carts) {
        this.auth = auth;
        this.carts = carts;
    }

    @GetMapping
    public String form(@SessionAttribute(CustomerSession.USER_ID) long id,
                       @RequestAttribute String customerName, Model model) {
        model.addAttribute("profileActive", true);
        model.addAttribute("customerName", customerName);
        model.addAttribute("cartCount", carts.count(id));
        return "ChangePassword";
    }

    @PostMapping
    public String change(@SessionAttribute(CustomerSession.USER_ID) long id,
                         @SessionAttribute(CustomerSession.VERSION) LocalDateTime version,
                         @RequestAttribute String customerName, @RequestParam MultiValueMap<String, String> fields,
                         HttpSession session, HttpServletResponse response, RedirectAttributes flash, Model model) {
        if (!FIELDS.containsAll(fields.keySet())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!fields.keySet().equals(FIELDS) || fields.values().stream().anyMatch(values -> values.size() != 1)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var result = auth.changePassword(id, version, fields.getFirst("currentPassword"),
                fields.getFirst("newPassword"), fields.getFirst("confirmPassword"));
        String problem = switch (result) {
            case WRONG_CURRENT -> "当前密码不正确，请重新输入。";
            case MISMATCH -> "两次输入的新密码不一致。";
            case SAME_PASSWORD -> "新密码不能与当前密码相同。";
            case INVALID_LENGTH -> "新密码须为 8 至 32 个字符。";
            case TOO_MANY_BYTES -> "新密码的 UTF-8 编码不能超过 72 字节。";
            case WHITESPACE -> "新密码不能包含空白或控制字符。";
            case WEAK -> "新密码须包含字母、数字、符号中的至少两类。";
            case FORBIDDEN -> throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            case CHANGED -> null;
        };
        if (problem == null) {
            session.invalidate();
            flash.addFlashAttribute("passwordChanged", true);
            return "redirect:/login";
        }
        response.setStatus(400);
        model.addAttribute("problem", problem);
        return form(id, customerName, model);
    }
}
