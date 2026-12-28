package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.ProductService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.Map;

@Controller
@RequestMapping("/products")
public class ProductController {
    private final ProductService products;

    public ProductController(ProductService products) {
        this.products = products;
    }

    @ModelAttribute("adminName")
    public String adminName(@RequestAttribute String adminName) {
        return adminName;
    }

    @GetMapping
    public String list(@RequestParam Map<String, String> params, Model model) {
        model.addAttribute("result", products.search(params));
        return "product-list";
    }

    @GetMapping({"/new", "/{id}/edit"})
    public String form(@PathVariable(required = false) Long id, Model model) {
        return render(id, null, model);
    }

    private String render(Long id, Map<String, String> submitted, Model model) {
        var row = id == null ? null : products.find(id);
        var fields = new HashMap<String, String>();
        if (submitted != null) {
            fields.putAll(submitted);
        } else if (row != null) {
            fields.put("name", row.getName());
            fields.put("categoryId", row.getCategoryId().toString());
            fields.put("price", row.getPrice().toPlainString());
            fields.put("coverImage", row.getCoverImage());
            fields.put("summary", row.getSummary());
            fields.put("description", row.getDescription());
            fields.put("sortOrder", row.getSortOrder().toString());
            fields.put("version", row.getVersion().toString());
        } else {
            fields.put("sortOrder", "0");
            fields.put("stock", "0");
            fields.put("coverImage", "images/logo.png");
        }
        model.addAttribute("row", row);
        model.addAttribute("fields", fields);
        model.addAttribute("choices", products.choices());
        return "product-form";
    }

    @PostMapping({"", "/{id}/edit"})
    public String save(@PathVariable(required = false) Long id, @RequestParam Map<String, String> fields,
                       Model model, HttpServletResponse response, RedirectAttributes flash) {
        try {
            if (id == null) products.create(fields);
            else products.edit(id, fields);
        } catch (ProductService.Invalid | DuplicateKeyException ex) {
            response.setStatus(400);
            model.addAttribute("problem", ex instanceof DuplicateKeyException ? "SKU 已存在" : ex.getMessage());
            return render(id, fields, model);
        }
        flash.addFlashAttribute("notice", id == null ? "商品已新增，当前为下架状态" : "商品资料已更新");
        return "redirect:/products";
    }

    @PostMapping("/{id}/status")
    public String status(@PathVariable long id, @RequestParam(defaultValue = "") String version,
                         @RequestParam(defaultValue = "") String status, RedirectAttributes flash) {
        products.changeStatus(id, version, status);
        flash.addFlashAttribute("notice", "ON_SALE".equals(status) ? "商品已上架" : "商品已下架");
        return "redirect:/products";
    }

    @ExceptionHandler({ProductService.Missing.class, ProductService.Conflict.class,
            ProductService.Invalid.class, MethodArgumentTypeMismatchException.class})
    public String error(Exception ex, Model model, HttpServletResponse response, @RequestAttribute String adminName) {
        int code = ex instanceof ProductService.Missing ? 404 : ex instanceof ProductService.Conflict ? 409 : 400;
        response.setStatus(code);
        model.addAttribute("adminName", adminName);
        model.addAttribute("problem", switch (code) {
            case 404 -> "商品不存在";
            case 409 -> "商品已发生变化，请刷新后重试";
            default -> ex instanceof ProductService.Invalid ? ex.getMessage() : "商品编号格式错误";
        });
        return "product-list";
    }
}
