package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpSession;
import org.csu.mypetstore.service.CartService;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import org.csu.mypetstore.service.OrderService;
import org.csu.mypetstore.service.OrderService.Shipping;
import org.csu.mypetstore.service.OrderService.Snapshot;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.HashMap;
import java.util.UUID;

@Controller
public class CheckoutController {
    private static final String SNAPSHOT = "checkoutSnapshot";
    private static final String SHIPPING = "checkoutShipping";
    private final CartService carts;
    private final OrderService orders;
    private final ResourceLoader resources;

    public CheckoutController(CartService carts, ResourceLoader resources, OrderService orders) {
        this.orders = orders;
        this.carts = carts;
        this.resources = resources;
    }

    @GetMapping("/checkout")
    public String open(HttpSession session, @SessionAttribute("customerId") long userId,
                       @RequestAttribute String customerName, Model model, RedirectAttributes flash) {
        Shipping saved = (Shipping) session.getAttribute(SHIPPING);
        return render(session, userId, customerName, model, flash,
                saved == null ? new Shipping("", "", "") : saved, null);
    }

    @PostMapping("/checkout")
    public String verify(HttpSession session, @SessionAttribute("customerId") long userId,
                         @RequestAttribute String customerName, Model model, RedirectAttributes flash,
                         @RequestParam(defaultValue = "") String recipient,
                         @RequestParam(defaultValue = "") String phone,
                         @RequestParam(defaultValue = "") String address,
                         @RequestParam(defaultValue = "") String confirmation,
                         @RequestParam(defaultValue = "") String action) {
        var shipping = new Shipping(recipient.strip(), phone.strip(), address.strip());
        session.setAttribute(SHIPPING, shipping.validFields());
        if ("place".equals(action)) {
            try {
                long id = orders.place(userId, (Snapshot) session.getAttribute(SNAPSHOT), confirmation, shipping);
                session.removeAttribute(SNAPSHOT);
                session.removeAttribute(SHIPPING);
                return "redirect:/orders/" + id;
            } catch (CartService.Forbidden ex) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            } catch (CartService.Rejected ex) {
                model.addAttribute("warning", ex.getMessage());
            } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException ex) {
                org.slf4j.LoggerFactory.getLogger(CheckoutController.class).error("订单事务失败", ex);
                flash.addFlashAttribute("warning", "订单提交异常，请重新检查购物车后重试");
                return "redirect:/checkout";
            }
            return render(session, userId, customerName, model, flash, shipping, null);
        }
        return render(session, userId, customerName, model, flash, shipping, confirmation);
    }

    @GetMapping("/orders/{id}")
    public String receipt(@PathVariable long id, @SessionAttribute("customerId") long userId,
                          @RequestAttribute String customerName, Model model) {
        var receipt = orders.receipt(userId, id);
        if (receipt == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var covers = new HashMap<Long, String>();
        for (var line : receipt.lines()) {
            covers.put(line.getId(), ProductImages.imagePath(resources, line.getCoverImageSnapshot()));
        }
        model.addAttribute("customerName", customerName);
        model.addAttribute("cartCount", carts.count(userId));
        model.addAttribute("covers", covers);
        model.addAttribute("order", receipt.order());
        model.addAttribute("lines", receipt.lines());
        return "ViewOrder";
    }

    private String render(HttpSession session, long userId, String customerName, Model model,
                          RedirectAttributes flash, Shipping shipping, String confirmation) {
        var cart = carts.read(userId);
        if (cart.lines().isEmpty() || cart.hasInvalid()) {
            session.removeAttribute(SNAPSHOT);
            flash.addFlashAttribute("warning", cart.lines().isEmpty() ? "购物车为空，无法结算"
                    : "部分商品不可结算，请调整数量或移除后重新确认");
            return "redirect:/cart";
        }

        var entries = OrderService.entries(cart);
        var previous = (Snapshot) session.getAttribute(SNAPSHOT);
        if (confirmation != null) {
            if (previous == null || previous.userId() != userId || !previous.token().equals(confirmation)
                    || !previous.entries().equals(entries)) {
                model.addAttribute("warning", "购物车、价格或确认页面已变化，请核对最新明细并重新确认。");
            } else if (shipping.error() != null) {
                model.addAttribute("warning", shipping.error());
            } else {
                model.addAttribute("verified", true);
            }
        }
        var snapshot = new Snapshot(userId, UUID.randomUUID().toString(), entries);
        session.setAttribute(SNAPSHOT, snapshot);
        var covers = new HashMap<Long, String>();
        for (var line : cart.lines()) {
            covers.put(line.item().getId(), ProductImages.imagePath(resources, line.product().getCoverImage()));
        }
        model.addAttribute("covers", covers);
        model.addAttribute("customerName", customerName);
        model.addAttribute("cartCount", cart.quantity());
        model.addAttribute("cart", cart);
        model.addAttribute("shipping", shipping);
        model.addAttribute("confirmation", snapshot.token());
        return "Checkout";
    }
}
