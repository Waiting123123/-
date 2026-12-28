package org.csu.mypetstore.controller;

import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.service.HomeService;
import org.csu.mypetstore.service.CartService;
import org.csu.mypetstore.service.CatalogService;
import org.springframework.web.bind.annotation.RequestParam;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.core.io.ResourceLoader;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

import org.csu.mypetstore.service.ProductDetailService;
import java.util.ArrayList;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Controller
public class ProductController {

    private final CartService cartService;
    private final HomeService homeService;
    private final ResourceLoader resources;

    private final CatalogService catalogService;

    private final ProductDetailService details;

    public ProductController(HomeService homeService, ResourceLoader resources, CatalogService catalogService,
                             ProductDetailService details, CartService cartService) {
        this.cartService = cartService;
        this.details = details;
        this.catalogService = catalogService;
        this.homeService = homeService;
        this.resources = resources;
    }

    @ModelAttribute
    public void navigation(HttpServletRequest request, Model model) {
        var session = request.getSession(false);
        int count = session != null && session.getAttribute(CustomerSession.USER_ID) instanceof Long id
                ? cartService.count(id) : 0;
        model.addAttribute("cartCount", count);
        model.addAttribute("customerName", request.getAttribute("customerName"));
        model.addAttribute("returnPath", request.getAttribute("returnPath"));
    }

    @GetMapping({"/", "/index"})
    public String index() {
        return "index";
    }

    @GetMapping("/main")
    public String main(Model model) {
        model.addAttribute("categoryNavigation", homeService.findCategoryNavigation());
        var newArrivals = homeService.findNewArrivals();
        var featuredProducts = homeService.findFeaturedProducts();
        Map<Long, String> covers = Stream.concat(newArrivals.stream(), featuredProducts.stream())
                .collect(Collectors.toMap(Product::getId, this::coverPath, (first, second) -> first));
        model.addAttribute("newArrivals", newArrivals);
        model.addAttribute("featuredProducts", featuredProducts);
        model.addAttribute("covers", covers);
        return "Main";
    }

    @GetMapping("/category")
    public String category(@RequestParam Map<String, String> params, Model model, HttpServletResponse response) {
        try {
            var result = catalogService.search(params);
            model.addAttribute("catalog", result);
            model.addAttribute("covers", result.products().stream()
                    .collect(Collectors.toMap(Product::getId, this::coverPath)));
        } catch (CatalogService.CategoryUnavailable ex) {
            response.setStatus(404);
            model.addAttribute("problem", "分类不可用");
        } catch (CatalogService.InvalidQuery ex) {
            response.setStatus(400);
            model.addAttribute("problem", ex.getMessage());
        } catch (DataAccessException ex) {
            response.setStatus(500);
            model.addAttribute("problem", "商品加载失败，请稍后重试。");
        }
        return "Category";
    }

    public record GalleryPhoto(String path, String alt) {}

    @GetMapping("/product")
    public String product(@RequestParam(name = "id", required = false) Long id,
                          Model model, HttpServletResponse response) {
        if (id == null || id <= 0) {
            response.setStatus(400);
            model.addAttribute("problem", "商品编号无效");
            return "Product";
        }
        try {
            var detail = details.findById(id).orElse(null);
            if (detail == null) {
                response.setStatus(404);
                model.addAttribute("problem", "商品不存在或已下架");
                return "Product";
            }
            Product item = detail.product();
            var gallery = new ArrayList<GalleryPhoto>();
            String cover = coverPath(item);
            int selected = -1;
            for (var image : detail.album()) {
                String alt = image.getAltText();
                String path = ProductImages.imagePath(resources, image.getImagePath());
                if (selected < 0 && path.equals(cover)) selected = gallery.size();
                gallery.add(new GalleryPhoto(path, alt == null || alt.isBlank() ? item.getName() : alt));
            }
            if (gallery.isEmpty()) {
                gallery.add(new GalleryPhoto(cover, item.getName()));
                selected = 0;
            }
            model.addAttribute("selected", selected);
            model.addAttribute("detail", detail);
            model.addAttribute("cover", cover);
            model.addAttribute("gallery", gallery);
            model.addAttribute("maxQty", Math.min(99, item.getStock()));
        } catch (DataAccessException ex) {
            response.setStatus(500);
            model.addAttribute("problem", "商品加载失败，请稍后重试。");
        }
        return "Product";
    }

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String loadFailed(Model model) {
        model.addAttribute("loadFailed", true);
        return "Main";
    }

    private String coverPath(Product product) {
        return ProductImages.imagePath(resources, product.getCoverImage());
    }
}
