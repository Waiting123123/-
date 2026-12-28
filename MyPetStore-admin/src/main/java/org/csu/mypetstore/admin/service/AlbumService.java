package org.csu.mypetstore.admin.service;

import org.csu.mypetstore.admin.entity.Product;
import org.csu.mypetstore.admin.mapper.ProductImageMapper;
import org.csu.mypetstore.admin.mapper.ProductImageMapper.Photo;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

@Service
public class AlbumService {
    private final ProductService products;
    private final ProductImageMapper images;
    private final List<String> paths;

    public AlbumService(ProductService products, ProductImageMapper images, ResourcePatternResolver resources)
            throws IOException {
        this.products = products;
        this.images = images;
        // 从构建时打包的站内图片生成白名单，用户输入不参与文件系统查找。
        Set<String> available = new TreeSet<>();
        for (var resource : resources.getResources("classpath:/static/images/**/*")) {
            String url = resource.getURL().toExternalForm();
            String path = url.substring(url.lastIndexOf("/static/images/") + "/static/".length());
            if (resource.isReadable() && path.matches("images/(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_-]+[.](png|jpe?g|webp|gif)")) {
                available.add(path);
            }
        }
        paths = List.copyOf(available);
    }

    public record Album(Product product, List<Photo> photos, List<String> paths) {
        public Photo photo(long id) {
            return photos.stream().filter(row -> row.id() == id).findFirst().orElseThrow(Missing::new);
        }
    }

    public static class Missing extends RuntimeException {}

    public static class Invalid extends RuntimeException {
        public Invalid(String message) { super(message); }
    }

    @Transactional(readOnly = true)
    public Album read(long productId) {
        return new Album(products.find(productId), images.list(productId), paths);
    }

    @Transactional
    public void save(long productId, Long imageId, String imagePath, String altText, String sortOrder) {
        products.find(productId);
        String path = imagePath.strip();
        if (path.isEmpty() || path.length() > 255 || !paths.contains(path)) {
            throw new Invalid("请选择已有的站内图片，路径须以 images/ 开头且不超过 255 个字符。");
        }
        String alt = altText.strip();
        if (alt.codePointCount(0, alt.length()) > 120) throw new Invalid("图片说明最多 120 个字符。");
        if (alt.isEmpty()) alt = null;
        int sort;
        try {
            if (!sortOrder.matches("[0-9]+")) throw new NumberFormatException();
            sort = Integer.parseInt(sortOrder);
        } catch (NumberFormatException ex) {
            throw new Invalid("排序须为 0 至 2147483647 的整数。");
        }
        if (imageId == null) {
            images.insert(productId, path, alt, sort);
        } else if (images.update(productId, imageId, path, alt, sort) != 1) {
            throw new Missing();
        }
    }

    @Transactional
    public void delete(long productId, long imageId) {
        products.find(productId);
        if (images.delete(productId, imageId) != 1) throw new Missing();
    }
}
