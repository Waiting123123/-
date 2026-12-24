package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.dto.CategoryNavigation;
import org.csu.mypetstore.entity.Category;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.mapper.CategoryMapper;
import org.csu.mypetstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class HomeService {

    private final CategoryMapper categoryMapper;
    private final ProductMapper productMapper;

    public HomeService(CategoryMapper categoryMapper, ProductMapper productMapper) {
        this.categoryMapper = categoryMapper;
        this.productMapper = productMapper;
    }

    public List<CategoryNavigation> findCategoryNavigation() {
        List<Category> categories = categoryMapper.selectList(Wrappers.<Category>lambdaQuery()
                .orderByAsc(Category::getSortOrder, Category::getId));

        Map<Long, List<Category>> childrenByParent = categories.stream()
                .filter(category -> category.getParentId() != null)
                .collect(Collectors.groupingBy(Category::getParentId));

        return categories.stream()
                .filter(category -> category.getParentId() == null)
                .map(category -> toNavigation(category,
                        childrenByParent.getOrDefault(category.getId(), List.of()).stream()
                                .map(child -> toNavigation(child, List.of()))
                                .toList()))
                .toList();
    }

    public List<Product> findNewArrivals() {
        return productMapper.selectList(Wrappers.<Product>lambdaQuery()
                .eq(Product::getStatus, "ON_SALE")
                .orderByDesc(Product::getCreatedAt, Product::getId)
                .last("LIMIT 3"));
    }

    public List<Product> findFeaturedProducts() {
        return productMapper.selectList(Wrappers.<Product>lambdaQuery()
                .eq(Product::getStatus, "ON_SALE")
                .orderByAsc(Product::getSortOrder, Product::getId)
                .last("LIMIT 4"));
    }

    private CategoryNavigation toNavigation(Category category, List<CategoryNavigation> children) {
        return new CategoryNavigation(category.getId(), category.getCode(), category.getName(), children);
    }
}
