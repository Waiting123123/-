package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.service.CartService;
import org.springframework.core.io.ResourceLoader;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;

@Controller
@RequestMapping("/cart")
public class CartController {
    private final CartService carts;
    private final ResourceLoader resources;

    public CartController(CartService carts, ResourceLoader resources) {
        this.carts = carts;
        this.resources = resources;
    }

    @GetMapping
    public String view(@SessionAttribute("customerId") long userId,
                       @RequestAttribute String customerName, Model model) {
        var cart = carts.read(userId);
        var covers = new HashMap<Long, String>();
        for (var line : cart.lines()) {
            covers.put(line.item().getId(), ProductImages.imagePath(resources,
                    line.product() == null ? null : line.product().getCoverImage()));
        }
        model.addAttribute("customerName", customerName);
        model.addAttribute("cartCount", cart.quantity());
        model.addAttribute("cart", cart);
        model.addAttribute("covers", covers);
        return "Cart";
    }

    @PostMapping("/add")
    public String add(@SessionAttribute("customerId") long userId, @RequestParam long productId,
                      @RequestParam int quantity, RedirectAttributes flash) {
        carts.add(userId, productId, quantity);
        flash.addFlashAttribute("notice", "已加入购物车");
        return "redirect:/cart";
    }

    @PostMapping("/update")
    public String update(@SessionAttribute("customerId") long userId, @RequestParam long id,
                         @RequestParam long version, @RequestParam int quantity, RedirectAttributes flash) {
        carts.update(userId, id, version, quantity);
        flash.addFlashAttribute("notice", "数量已更新");
        return "redirect:/cart";
    }

    @PostMapping("/remove")
    public String remove(@SessionAttribute("customerId") long userId, @RequestParam long id,
                         @RequestParam long version, RedirectAttributes flash) {
        carts.remove(userId, id, version);
        flash.addFlashAttribute("notice", "商品已移除");
        return "redirect:/cart";
    }

    @ExceptionHandler(CartService.Rejected.class)
    public String rejected(CartService.Rejected ex, RedirectAttributes flash) {
        flash.addFlashAttribute("warning", ex.getMessage());
        return "redirect:/cart";
    }

    @ExceptionHandler({CartService.Forbidden.class, DataAccessException.class,
            MethodArgumentTypeMismatchException.class, org.springframework.web.bind.MissingServletRequestParameterException.class})
    public String error(Exception ex, HttpServletResponse response, Model model) {
        int status = ex instanceof CartService.Forbidden ? 403 : ex instanceof DataAccessException ? 500 : 400;
        response.setStatus(status);
        model.addAttribute("problem", switch (status) {
            case 403 -> "无权操作该购物车条目";
            case 500 -> "购物车加载失败，请稍后重试";
            default -> "购物车参数错误，请检查数量和商品编号";
        });
        return "Cart";
    }
}
