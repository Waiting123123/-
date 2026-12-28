package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.OrderService;
import org.csu.mypetstore.admin.service.OrderService.Filter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

@Controller
@RequestMapping("/orders")
public class OrderController {
    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @ModelAttribute
    public void common(@RequestAttribute String adminName, Model model) {
        model.addAttribute("adminName", adminName);
        model.addAttribute("states", OrderService.STATES);
    }

    @GetMapping
    public String list(@RequestParam Map<String, String> params, Model model) {
        var filter = Filter.parse(params);
        model.addAttribute("filter", filter);
        model.addAttribute("result", orders.search(filter));
        return "order-list";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable long id, @RequestParam Map<String, String> params,
                         HttpServletResponse response, Model model) {
        model.addAttribute("filter", Filter.parse(params));
        var detail = orders.detail(id);
        if (detail == null) {
            response.setStatus(404);
            model.addAttribute("problem", "订单不存在，请返回列表重新查询");
            return "order-list";
        }
        model.addAttribute("detail", detail);
        return "order-detail";
    }

    @ExceptionHandler({OrderService.Invalid.class, MethodArgumentTypeMismatchException.class})
    public String invalid(Exception ex, HttpServletResponse response, @RequestAttribute String adminName, Model model) {
        response.setStatus(400);
        model.addAttribute("adminName", adminName);
        model.addAttribute("problem", ex instanceof OrderService.Invalid ? ex.getMessage() : "订单编号须为有效整数");
        return "order-list";
    }
}
