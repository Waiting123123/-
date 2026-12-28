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

    public static class InvalidQuery extends IllegalArgumentException {
        private InvalidQuery(String message) { super(message); }
    }

    private static <T> T parse(String value, java.util.function.Function<String, T> parser, String hint) {
        try {
            return parser.apply(value);
        } catch (IllegalArgumentException ex) {
            throw new InvalidQuery(hint);
        }
    }

    private final HomeService homeService;
    private final ProductMapper products;

    public CatalogService(HomeService homeService, ProductMapper products) {
        this.homeService = homeService;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public Result search(Map<String, String> params) {
        int page = Math.max(1, parse(params.getOrDefault("page", "1"), Integer::parseInt, "页码须为有效整数"));
        String sizeHint = "每页条数须为 1 至 50 之间的整数";
        int size = parse(params.getOrDefault("pageSize", "6"), Integer::parseInt, sizeHint);
        Sort sort = parse(params.getOrDefault("sort", "DEFAULT"), Sort::valueOf, "请选择有效的排序方式");
        ProductType type = parse(params.getOrDefault("productType", "ALL"), ProductType::valueOf, "请选择有效的商品类型");
        String keyword = params.getOrDefault("keyword", "").strip();
        String idHint = "分类编号须为有效正整数";
        Long id = params.containsKey("categoryId") ? parse(params.get("categoryId"), Long::valueOf, idHint) : null;
        if (size < 1 || size > 50) throw new InvalidQuery(sizeHint);
        if (keyword.codePointCount(0, keyword.length()) > 120) throw new InvalidQuery("搜索关键词不能超过 120 个字符");
        if (id != null && id <= 0) throw new InvalidQuery(idHint);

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
