package org.csu.mypetstore.admin.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.csu.mypetstore.admin.service.AlbumService;
import org.csu.mypetstore.admin.service.ProductService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/products/{productId}/images")
public class AlbumController {
    private final AlbumService albums;

    public AlbumController(AlbumService albums) {
        this.albums = albums;
    }

    @ModelAttribute("adminName")
    public String adminName(@RequestAttribute String adminName) {
        return adminName;
    }

    @GetMapping({"", "/{imageId}/edit"})
    public String view(@PathVariable long productId, @PathVariable(required = false) Long imageId, Model model) {
        var album = albums.read(productId);
        var row = imageId == null ? null : album.photo(imageId);
        model.addAttribute("album", album);
        model.addAttribute("imageId", imageId);
        model.addAttribute("path", row == null ? "" : row.imagePath());
        model.addAttribute("alt", row == null ? "" : row.altText());
        model.addAttribute("sort", row == null ? 0 : row.sortOrder());
        return "product-images";
    }

    @PostMapping({"", "/{imageId}/edit"})
    public String save(@PathVariable long productId, @PathVariable(required = false) Long imageId,
                       @RequestParam(defaultValue = "") String imagePath,
                       @RequestParam(defaultValue = "") String altText,
                       @RequestParam(defaultValue = "") String sortOrder,
                       HttpServletResponse response, Model model, RedirectAttributes flash) {
        try {
            albums.save(productId, imageId, imagePath, altText, sortOrder);
        } catch (AlbumService.Invalid ex) {
            view(productId, imageId, model);
            response.setStatus(400);
            model.addAttribute("problem", ex.getMessage());
            model.addAttribute("path", imagePath);
            model.addAttribute("alt", altText);
            model.addAttribute("sort", sortOrder);
            return "product-images";
        }
        flash.addFlashAttribute("notice", imageId == null ? "图片已加入相册。" : "图片资料和排序已保存。");
        return "redirect:/products/" + productId + "/images";
    }

    @PostMapping("/{imageId}/delete")
    public String delete(@PathVariable long productId, @PathVariable long imageId, RedirectAttributes flash) {
        albums.delete(productId, imageId);
        flash.addFlashAttribute("notice", "已移除相册记录，图片文件和商品封面保持不变。");
        return "redirect:/products/" + productId + "/images";
    }

    @ExceptionHandler({ProductService.Missing.class, AlbumService.Missing.class, MethodArgumentTypeMismatchException.class})
    public String unavailable(Exception ex, HttpServletResponse response, @RequestAttribute String adminName, Model model) {
        boolean invalid = ex instanceof MethodArgumentTypeMismatchException;
        response.setStatus(invalid ? 400 : 404);
        model.addAttribute("adminName", adminName);
        model.addAttribute("problem", invalid ? "商品和图片编号须为有效整数" : "商品或相册图片不存在");
        return "product-list";
    }
}
