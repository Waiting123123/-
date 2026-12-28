package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.dto.CategoryNavigation;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class CatalogService {
    public enum Sort { DEFAULT, PRICE_ASC, PRICE_DESC, NEWEST }
    public enum ProductType { ALL, PETS, SUPPLIES }

    public record Result(List<CategoryNavigation> categories, Long categoryId, String categoryName,
                         ProductType productType, String keyword, Sort sort, int page, int pageSize,
                         long total, long pages, List<Product> products) {}

    public static class CategoryUnavailable extends RuntimeException {}

    private final HomeService homeService;
    private final ProductMapper products;

    public CatalogService(HomeService homeService, ProductMapper products) {
        this.homeService = homeService;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public Result search(Map<String, String> params) {
        int page = Math.max(1, Integer.parseInt(params.getOrDefault("page", "1")));
        int size = Integer.parseInt(params.getOrDefault("pageSize", "6"));
        Sort sort = Sort.valueOf(params.getOrDefault("sort", "DEFAULT"));
        ProductType type = ProductType.valueOf(params.getOrDefault("productType", "ALL"));
        String keyword = params.getOrDefault("keyword", "").strip();
        Long id = params.containsKey("categoryId") ? Long.valueOf(params.get("categoryId")) : null;
        if (size < 1 || size > 50 || keyword.codePointCount(0, keyword.length()) > 120
                || (id != null && id <= 0)) {
            throw new IllegalArgumentException();
        }

        var categories = homeService.findCategoryNavigation();
        CategoryNavigation selected = null;
        boolean customChild = false;
        if (id != null) {
            for (var root : categories) {
                if (root.id().equals(id)) {
                    selected = root;
                    break;
                }
                for (var child : root.children()) {
                    if (child.id().equals(id)) {
                        // 自定义二级分类没有教学类型后缀时，按本身的 ID 精确筛选。
                        var childType = typeOf(root, child);
                        customChild = childType == null;
                        selected = customChild ? child : root;
                        type = childType == null ? ProductType.ALL : childType;
                        break;
                    }
                }
                if (selected != null) break;
            }
            if (selected == null) throw new CategoryUnavailable();
        }

        var query = Wrappers.<Product>lambdaQuery().eq(Product::getStatus, "ON_SALE");
        if (customChild) {
            query.eq(Product::getCategoryId, selected.id());
        } else if (selected != null || type != ProductType.ALL) {
            List<Long> ids = new ArrayList<>();
            for (var root : selected == null ? categories : List.of(selected)) {
                for (var child : root.children()) {
                    if (type == ProductType.ALL || typeOf(root, child) == type) ids.add(child.id());
                }
            }
            if (ids.isEmpty()) query.apply("1 = 0");
            else query.in(Product::getCategoryId, ids);
        }
        // LOCATE 按字面量查找，百分号和下划线没有通配含义。
        if (!keyword.isEmpty()) query.apply("LOCATE({0}, name) > 0", keyword);
        long total = products.selectCount(query);
        long offset = (long) (page - 1) * size;
        switch (sort) {
            case DEFAULT -> query.orderByAsc(Product::getSortOrder, Product::getId);
            case PRICE_ASC -> query.orderByAsc(Product::getPrice, Product::getId);
            case PRICE_DESC -> query.orderByDesc(Product::getPrice).orderByAsc(Product::getId);
            case NEWEST -> query.orderByDesc(Product::getCreatedAt, Product::getId);
        }
        List<Product> rows = offset >= total ? List.of()
                : products.selectList(query.last("LIMIT " + size + " OFFSET " + offset));
        return new Result(categories, selected == null ? null : selected.id(),
                selected == null ? "全部商品" : selected.name(), type, keyword, sort, page, size,
                total, (total + size - 1) / size, rows);
    }

    // 教学库的二级分类编码由大类编码和类型后缀组成。
    private ProductType typeOf(CategoryNavigation root, CategoryNavigation child) {
        if (child.code().equalsIgnoreCase(root.code() + "_PETS")) return ProductType.PETS;
        if (child.code().equalsIgnoreCase(root.code() + "_SUPPLIES")) return ProductType.SUPPLIES;
        return null;
    }
}
