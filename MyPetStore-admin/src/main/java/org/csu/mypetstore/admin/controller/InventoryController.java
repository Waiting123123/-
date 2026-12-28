package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.ProductService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;

@Controller
@RequestMapping("/inventory")
public class InventoryController {
    private final ProductService products;

    public InventoryController(ProductService products) {
        this.products = products;
    }

    @ModelAttribute("adminName")
    public String adminName(@RequestAttribute String adminName) {
        return adminName;
    }

    @GetMapping
    public String list(@RequestParam Map<String, String> params, Model model) {
        model.addAttribute("result", products.search(params));
        return "inventory";
    }

    @PostMapping("/{id}/restock")
    public String restock(@PathVariable long id, @RequestParam(defaultValue = "") String quantity,
                          @RequestParam Map<String, String> params, RedirectAttributes flash) {
        var result = products.restock(id, quantity);
        for (String filter : java.util.List.of("rootId", "categoryId", "keyword", "status", "pageSize", "page")) {
            if (params.containsKey(filter)) flash.addAttribute(filter, params.get(filter));
        }
        flash.addFlashAttribute("notice", result.sku() + " 已补货 " + result.quantity()
                + " 件，本次补货后库存为 " + result.stock() + " 件。");
        return "redirect:/inventory";
    }

    @ExceptionHandler({ProductService.Invalid.class, ProductService.Missing.class,
            MethodArgumentTypeMismatchException.class})
    public String error(Exception ex, Model model, HttpServletResponse response, @RequestAttribute String adminName) {
        boolean missing = ex instanceof ProductService.Missing;
        response.setStatus(missing ? 404 : 400);
        model.addAttribute("adminName", adminName);
        model.addAttribute("problem", missing ? "商品不存在" :
                ex instanceof ProductService.Invalid ? ex.getMessage() : "商品编号格式错误");
        return "inventory";
    }
}
