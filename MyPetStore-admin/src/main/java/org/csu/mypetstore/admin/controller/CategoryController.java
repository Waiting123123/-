package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.CategoryService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;

@Controller
@RequestMapping("/categories")
public class CategoryController {
    private final CategoryService categories;

    public CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @ModelAttribute("adminName")
    public String adminName(@RequestAttribute String adminName) {
        return adminName;
    }

    @GetMapping
    public String list(@RequestParam Map<String, String> params, Model model) {
        String keyword = params.getOrDefault("keyword", "").strip();
        int page = Math.max(1, Integer.parseInt(params.getOrDefault("page", "1")));
        int size = Integer.parseInt(params.getOrDefault("pageSize", "10"));
        model.addAttribute("keyword", keyword);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("result", categories.list(keyword, page, size));
        return "category-list";
    }

    @GetMapping("/new")
    public String createForm(@RequestParam(required = false) Long parentId, Model model) {
        if (parentId != null && categories.find(parentId).getParentId() != null)
            throw new CategoryService.Invalid("不能在二级分类下新增分类");
        return form(null, Map.of("parentId", parentId == null ? "" : parentId.toString()), model);
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable long id, Model model) {
        return form(id, Map.of(), model);
    }

    private String form(Long id, Map<String, String> fields, Model model) {
        var row = id == null ? null : categories.find(id);
        model.addAttribute("row", row);
        if (row == null) {
            model.addAttribute("roots", categories.roots());
            model.addAttribute("parentId", fields.getOrDefault("parentId", ""));
            model.addAttribute("code", fields.getOrDefault("code", ""));
        } else {
            model.addAttribute("parentName", row.getParentId() == null ? "无（一级分类）"
                    : categories.find(row.getParentId()).getName());
        }
        model.addAttribute("name", fields.getOrDefault("name", row == null ? "" : row.getName()));
        model.addAttribute("sort", fields.getOrDefault("sortOrder", row == null ? "0" : row.getSortOrder().toString()));
        return "category-form";
    }

    @PostMapping({"", "/{id}/edit"})
    public String save(@PathVariable(required = false) Long id, @RequestParam Map<String, String> fields,
                       Model model, HttpServletResponse response, RedirectAttributes flash) {
        String name = fields.getOrDefault("name", "");
        String sort = fields.getOrDefault("sortOrder", "");
        try {
            if (id == null) {
                categories.create(fields.getOrDefault("code", ""), name, fields.getOrDefault("parentId", ""), sort);
            } else {
                if (fields.containsKey("code") || fields.containsKey("parentId"))
                    throw new CategoryService.Invalid("分类编码和父分类创建后不可修改");
                categories.edit(id, name, sort);
            }
        } catch (CategoryService.Invalid | DuplicateKeyException ex) {
            response.setStatus(400);
            model.addAttribute("problem", ex instanceof DuplicateKeyException
                    ? "分类编码或同级名称已存在，请检查后重试" : ex.getMessage());
            return form(id, fields, model);
        }
        flash.addFlashAttribute("notice", id == null ? "分类已新增" : "分类已更新");
        return "redirect:/categories";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes flash) {
        try {
            categories.delete(id);
            flash.addFlashAttribute("notice", "分类已删除");
        } catch (CategoryService.Invalid ex) {
            flash.addFlashAttribute("warning", ex.getMessage());
        } catch (DataIntegrityViolationException ex) {
            flash.addFlashAttribute("warning", "该分类仍被引用，不能删除");
        }
        return "redirect:/categories";
    }

    @ExceptionHandler({CategoryService.Missing.class, CategoryService.Invalid.class,
            MethodArgumentTypeMismatchException.class, NumberFormatException.class})
    public String invalid(Exception ex, Model model, HttpServletResponse response, @RequestAttribute String adminName) {
        boolean missing = ex instanceof CategoryService.Missing;
        response.setStatus(missing ? 404 : 400);
        model.addAttribute("adminName", adminName);
        model.addAttribute("problem", missing ? "分类不存在或已删除" :
                ex instanceof CategoryService.Invalid ? ex.getMessage() : "分类编号、页码和每页条数须为有效整数");
        return "category-list";
    }
}
