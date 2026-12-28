package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.CustomerService;
import org.csu.mypetstore.admin.service.CustomerService.Filter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;

@Controller
@RequestMapping("/users")
public class CustomerController {
    private final CustomerService customers;

    public CustomerController(CustomerService customers) {
        this.customers = customers;
    }

    @ModelAttribute
    void common(@RequestAttribute String adminName, Model model) {
        model.addAttribute("adminName", adminName);
    }

    @GetMapping
    public String list(@RequestParam Map<String, String> params, Model model) {
        var filter = Filter.parse(params);
        model.addAttribute("filter", filter);
        model.addAttribute("result", customers.search(filter));
        return "user-list";
    }

    @PostMapping("/{id}/status")
    public String update(@PathVariable long id, @RequestParam Map<String, String> params,
                         HttpServletResponse response, Model model, RedirectAttributes redirect) {
        var filter = Filter.parse(params);
        String target = params.get("target");
        var result = customers.changeStatus(id, target);
        if (result == CustomerService.Result.UNAVAILABLE) {
            response.setStatus(403);
            model.addAttribute("problem", "无权操作该账号");
            return "user-list";
        }
        String state = "ENABLED".equals(target) ? "启用" : "禁用";
        redirect.addFlashAttribute("notice", "账号 ID " + id + " 已" + state
                + (result == CustomerService.Result.UNCHANGED ? "，无需重复操作。" : "。"));
        redirect.addAttribute("username", filter.username()).addAttribute("status", filter.status())
                .addAttribute("page", filter.page()).addAttribute("pageSize", filter.size());
        return "redirect:/users";
    }

    @ExceptionHandler({CustomerService.Invalid.class, MethodArgumentTypeMismatchException.class})
    public String invalid(Exception ex, HttpServletResponse response, @RequestAttribute String adminName, Model model) {
        response.setStatus(400);
        model.addAttribute("adminName", adminName);
        model.addAttribute("problem", ex instanceof CustomerService.Invalid ? ex.getMessage() : "用户编号须为有效整数");
        return "user-list";
    }
}
