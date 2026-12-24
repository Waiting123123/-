package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.entity.Category;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.entity.ProductImage;
import org.csu.mypetstore.mapper.CategoryMapper;
import org.csu.mypetstore.mapper.ProductImageMapper;
import org.csu.mypetstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class ProductDetailService {
    public record Detail(Product product, Category root, Category child, List<ProductImage> album) {}

    private final ProductMapper products;
    private final CategoryMapper categories;
    private final ProductImageMapper images;

    public ProductDetailService(ProductMapper products, CategoryMapper categories, ProductImageMapper images) {
        this.products = products;
        this.categories = categories;
        this.images = images;
    }

    @Transactional(readOnly = true)
    public Optional<Detail> findById(long id) {
        Product product = products.selectOne(Wrappers.<Product>lambdaQuery()
                .eq(Product::getId, id).eq(Product::getStatus, "ON_SALE"));
        if (product == null) return Optional.empty();

        Category child = categories.selectById(product.getCategoryId());
        Category root = categories.selectById(child.getParentId());
        var album = images.selectList(Wrappers.<ProductImage>lambdaQuery()
                .eq(ProductImage::getProductId, id)
                .orderByAsc(ProductImage::getSortOrder, ProductImage::getId));
        return Optional.of(new Detail(product, root, child, album));
    }
}
