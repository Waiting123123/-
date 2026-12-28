package org.csu.mypetstore.controller;

import jakarta.servlet.http.HttpSession;
import org.csu.mypetstore.service.CartService;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/checkout")
public class CheckoutController {
    private static final String SNAPSHOT = "checkoutSnapshot";
    private static final String SHIPPING = "checkoutShipping";
    private final CartService carts;
    private final ResourceLoader resources;

    public CheckoutController(CartService carts, ResourceLoader resources) {
        this.carts = carts;
        this.resources = resources;
    }

    private record Entry(long itemId, long productId, int quantity, long version, BigDecimal price) {}
    private record Snapshot(long userId, String token, List<Entry> entries) {}

    public record Shipping(String recipient, String phone, String address) {
        private static boolean valid(String text, int max) {
            return !text.isBlank() && text.codePointCount(0, text.length()) <= max;
        }

        String error() {
            if (!valid(recipient, 50)) return "收货人须为 1 至 50 个字符";
            if (!valid(phone, 30)) return "联系电话须为 1 至 30 个字符";
            if (!valid(address, 255)) return "详细地址须为 1 至 255 个字符";
            return null;
        }

        Shipping validFields() {
            return new Shipping(valid(recipient, 50) ? recipient : "",
                    valid(phone, 30) ? phone : "", valid(address, 255) ? address : "");
        }
    }

    @GetMapping
    public String open(HttpSession session, @SessionAttribute("customerId") long userId,
                       @RequestAttribute String customerName, Model model, RedirectAttributes flash) {
        Shipping saved = (Shipping) session.getAttribute(SHIPPING);
        return render(session, userId, customerName, model, flash,
                saved == null ? new Shipping("", "", "") : saved, null);
    }

    @PostMapping
    public String verify(HttpSession session, @SessionAttribute("customerId") long userId,
                         @RequestAttribute String customerName, Model model, RedirectAttributes flash,
                         @RequestParam(defaultValue = "") String recipient,
                         @RequestParam(defaultValue = "") String phone,
                         @RequestParam(defaultValue = "") String address,
                         @RequestParam(defaultValue = "") String confirmation) {
        var shipping = new Shipping(recipient.strip(), phone.strip(), address.strip());
        session.setAttribute(SHIPPING, shipping.validFields());
        return render(session, userId, customerName, model, flash, shipping, confirmation);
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

        var entries = cart.lines().stream().map(line -> new Entry(line.item().getId(),
                line.item().getProductId(), line.item().getQuantity(), line.item().getVersion(),
                line.product().getPrice())).toList();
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
