package org.csu.mypetstore.controller;

import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.service.HomeService;
import org.springframework.core.io.ResourceLoader;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Controller
public class ProductController {

    private final HomeService homeService;
    private final ResourceLoader resources;

    public ProductController(HomeService homeService, ResourceLoader resources) {
        this.homeService = homeService;
        this.resources = resources;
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

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String loadFailed(Model model) {
        model.addAttribute("loadFailed", true);
        return "Main";
    }

    private String coverPath(Product product) {
        String path = product.getCoverImage();
        if (path != null && path.startsWith("images/") && !path.contains("..")
                && resources.getResource("classpath:/static/" + path).isReadable()) {
            return "/" + path;
        }
        return "/images/logo.png";
    }
}
