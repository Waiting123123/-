package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.service.CartService;
import org.csu.mypetstore.service.OrderService;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@Controller
@RequestMapping("/orders")
public class OrderController {
    private final OrderService orders;
    private final CartService carts;
    private final ResourceLoader resources;

    public OrderController(OrderService orders, CartService carts, ResourceLoader resources) {
        this.orders = orders;
        this.carts = carts;
        this.resources = resources;
    }

    private static final Map<String, String> STATES;
    static {
        var states = new LinkedHashMap<String, String>();
        states.put("ALL", "全部");
        states.put("PENDING_PAYMENT", "待支付");
        states.put("PAID", "待发货");
        states.put("SHIPPED", "已发货");
        states.put("COMPLETED", "已完成");
        states.put("CANCELLED", "已取消");
        STATES = java.util.Collections.unmodifiableMap(states);
    }

    @ModelAttribute
    void navigation(@SessionAttribute("customerId") long userId, @RequestAttribute String customerName, Model model) {
        model.addAttribute("states", STATES);
        model.addAttribute("customerName", customerName);
        model.addAttribute("cartCount", carts.count(userId));
        model.addAttribute("ordersActive", true);
    }

    private String error(HttpServletResponse response, Model model, int code, String message) {
        response.setStatus(code);
        model.addAttribute("problem", message);
        return "ListOrders";
    }

    @GetMapping
    public String list(@SessionAttribute("customerId") long userId, @RequestParam Map<String, String> params,
                       HttpServletResponse response, Model model) {
        String status = params.getOrDefault("status", "ALL");
        String orderNo = params.getOrDefault("orderNo", "").strip();
        if (!STATES.containsKey(status))
            return error(response, model, 400, "订单状态无效");
        if (orderNo.codePointCount(0, orderNo.length()) > 40)
            return error(response, model, 400, "订单号不能超过 40 个字符");
        int page;
        int size;
        try {
            page = Math.max(1, Integer.parseInt(params.getOrDefault("page", "1")));
        } catch (NumberFormatException ex) {
            return error(response, model, 400, "页码须为有效整数");
        }
        try {
            size = Integer.parseInt(params.getOrDefault("pageSize", "10"));
        } catch (NumberFormatException ex) {
            size = 0;
        }
        if (size < 1 || size > 50) return error(response, model, 400, "每页条数须为 1 至 50 的整数");
        var result = orders.list(userId, status, orderNo, page, size);
        var covers = new HashMap<Long, String>();
        for (var row : result.rows()) {
            covers.put(row.order().getId(), ProductImages.imagePath(resources, row.lines().getFirst().getCoverImageSnapshot()));
        }
        model.addAttribute("covers", covers);
        model.addAttribute("result", result);
        model.addAttribute("status", status);
        model.addAttribute("orderNo", orderNo);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        return "ListOrders";
    }

    @GetMapping("/{id}/payment")
    public String payment(@PathVariable long id, @SessionAttribute("customerId") long userId,
                          HttpServletResponse response, Model model, RedirectAttributes flash) {
        var receipt = orders.receipt(userId, id);
        if (receipt == null) return error(response, model, 403, "无权查看该订单");
        if (!"PENDING_PAYMENT".equals(receipt.order().getStatus())) {
            flash.addFlashAttribute("notice", "只有待支付订单可以模拟支付。");
            return "redirect:/orders/" + id;
        }
        model.addAttribute("order", receipt.order());
        return "Payment";
    }

    @PostMapping("/{id}/payment")
    public String simulate(@PathVariable long id, @SessionAttribute("customerId") long userId,
                           @RequestParam(defaultValue = "") String outcome,
                           HttpServletResponse response, Model model, RedirectAttributes flash) {
        OrderService.Simulation choice;
        try {
            choice = OrderService.Simulation.valueOf(outcome);
        } catch (IllegalArgumentException ex) {
            return error(response, model, 400, "请选择模拟支付成功或失败");
        }
        try {
            switch (orders.pay(userId, id, choice)) {
                case FORBIDDEN -> { return error(response, model, 403, "无权操作该订单"); }
                case PAID -> flash.addFlashAttribute("notice", "教学模拟支付成功，订单待发货。");
                case FAILED -> flash.addFlashAttribute("notice", "模拟支付失败，订单仍待支付，可重试或取消。");
                case ALREADY_PAID -> flash.addFlashAttribute("notice", "该订单已模拟支付，无需重复操作。");
                case NOT_PENDING -> flash.addFlashAttribute("notice", "当前订单状态不允许支付。");
            }
            return "redirect:/orders/" + id;
        } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException
                 | IllegalStateException ex) {
            org.slf4j.LoggerFactory.getLogger(OrderController.class).error("模拟支付异常，订单 ID {}", id, ex);
            return error(response, model, 500, "模拟支付异常，请返回订单列表核对状态后重试。");
        }
    }

    @PostMapping("/{id}/confirm-receipt")
    public String confirmReceipt(@PathVariable long id, @SessionAttribute("customerId") long userId,
                                 HttpServletResponse response, Model model, RedirectAttributes flash) {
        try {
            switch (orders.confirmReceipt(userId, id)) {
                case FORBIDDEN -> { return error(response, model, 403, "无权操作该订单"); }
                case COMPLETED -> flash.addFlashAttribute("notice", "确认收货成功，订单已完成。");
                case ALREADY_COMPLETED -> flash.addFlashAttribute("notice", "订单已完成，无需重复确认收货。");
                case NOT_SHIPPED -> flash.addFlashAttribute("notice", "只有已发货的订单可以确认收货。");
            }
            return "redirect:/orders/" + id;
        } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException
                 | IllegalStateException ex) {
            org.slf4j.LoggerFactory.getLogger(OrderController.class).error("确认收货失败，订单 ID {}", id, ex);
            return error(response, model, 500, "确认收货失败，请返回订单列表核对状态后重试。");
        }
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable String id, @SessionAttribute("customerId") long userId,
                         HttpServletResponse response, Model model, RedirectAttributes flash) {
        long key;
        try {
            key = Long.parseLong(id);
        } catch (NumberFormatException ex) {
            return error(response, model, 400, "订单编号格式错误");
        }
        try {
            var result = orders.cancel(userId, key);
            switch (result) {
                case FORBIDDEN -> { return error(response, model, 403, "无权操作该订单"); }
                case CANCELLED -> flash.addFlashAttribute("notice", "订单已取消，库存已释放。");
                case ALREADY_CANCELLED -> flash.addFlashAttribute("notice", "该订单已取消，无需重复操作。");
                case NOT_PENDING -> flash.addFlashAttribute("notice", "只有待支付订单可以取消。");
            }
            return "redirect:/orders/" + key;
        } catch (OrderService.StockRestoreConflict ex) {
            return error(response, model, 409, "库存恢复超过上限，订单未取消，请联系管理员。");
        } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException
                 | IllegalStateException ex) {
            org.slf4j.LoggerFactory.getLogger(OrderController.class).error("取消订单失败，订单 ID {}", key, ex);
            return error(response, model, 500, "取消订单失败，请返回订单列表核对状态后重试。");
        }
    }

    @GetMapping("/{id}")
    public String receipt(@PathVariable String id, @SessionAttribute("customerId") long userId,
                          HttpServletResponse response, Model model) {
        long key;
        try {
            key = Long.parseLong(id);
        } catch (NumberFormatException ex) {
            return error(response, model, 400, "订单编号格式错误");
        }
        var receipt = orders.receipt(userId, key);
        if (receipt == null) return error(response, model, 403, "无权查看该订单");
        var covers = new HashMap<Long, String>();
        for (var line : receipt.lines()) {
            covers.put(line.getId(), ProductImages.imagePath(resources, line.getCoverImageSnapshot()));
        }
        model.addAttribute("covers", covers);
        model.addAttribute("order", receipt.order());
        model.addAttribute("quantity", receipt.quantity());
        model.addAttribute("lines", receipt.lines());
        return "ViewOrder";
    }
}
