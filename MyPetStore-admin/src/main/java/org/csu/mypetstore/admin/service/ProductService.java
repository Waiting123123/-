package org.csu.mypetstore.admin.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.admin.entity.Category;
import org.csu.mypetstore.admin.entity.Product;
import org.csu.mypetstore.admin.mapper.CategoryMapper;
import org.csu.mypetstore.admin.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ProductService {
    private final ProductMapper products;
    private final CategoryMapper categories;

    public ProductService(ProductMapper products, CategoryMapper categories) {
        this.products = products;
        this.categories = categories;
    }

    public static class Invalid extends RuntimeException {
        public Invalid(String reason) { super(reason); }
    }
    public static class Missing extends RuntimeException {}
    public static class Conflict extends RuntimeException {}

    public record Choices(List<Category> roots, List<Category> children, Map<Long, Category> byId) {}
    public record Page(List<Product> rows, long total, long pages, int page, int size,
                       Long rootId, Long categoryId, String keyword, String status, Choices choices) {}

    public Choices choices() {
        var all = categories.selectList(Wrappers.<Category>lambdaQuery()
                .orderByAsc(Category::getSortOrder, Category::getId));
        return new Choices(all.stream().filter(c -> c.getParentId() == null).toList(),
                all.stream().filter(c -> c.getParentId() != null).toList(),
                all.stream().collect(Collectors.toMap(Category::getId, Function.identity())));
    }

    private Long id(String value) {
        if (value == null || value.isEmpty()) return null;
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ex) {
            throw new Invalid("分类编号须为整数");
        }
    }

    @Transactional(readOnly = true)
    public Page search(Map<String, String> params) {
        int page, size;
        try {
            page = Math.max(1, Integer.parseInt(params.getOrDefault("page", "1")));
            size = Integer.parseInt(params.getOrDefault("pageSize", "10"));
        } catch (NumberFormatException ex) {
            throw new Invalid("页码和每页条数须为有效整数");
        }
        if (size < 1 || size > 50) throw new Invalid("每页条数须在 1 至 50 之间");
        String keyword = text(params.getOrDefault("keyword", ""), "商品名称", 120, false);
        String status = params.getOrDefault("status", "ALL");
        if (!Set.of("ALL", "DRAFT", "ON_SALE").contains(status)) throw new Invalid("商品状态无效");
        Long rootId = id(params.get("rootId"));
        Long childId = id(params.get("categoryId"));
        var choices = choices();
        if (rootId != null) {
            var root = choices.byId().get(rootId);
            if (root == null || root.getParentId() != null) throw new Invalid("一级分类不可用");
        }
        var query = Wrappers.<Product>lambdaQuery().eq(!"ALL".equals(status), Product::getStatus, status);
        if (childId != null) {
            var child = choices.byId().get(childId);
            if (child == null || child.getParentId() == null) throw new Invalid("二级分类不可用");
            if (rootId != null && !rootId.equals(child.getParentId())) throw new Invalid("两级分类不匹配");
            query.eq(Product::getCategoryId, childId);
        } else if (rootId != null) {
            var ids = choices.children().stream().filter(c -> rootId.equals(c.getParentId()))
                    .map(Category::getId).toList();
            if (ids.isEmpty()) query.apply("1 = 0");
            else query.in(Product::getCategoryId, ids);
        }
        if (!keyword.isEmpty()) query.apply("LOCATE({0}, name) > 0", keyword);
        long total = products.selectCount(query);
        long offset = (long) (page - 1) * size;
        List<Product> rows = offset >= total ? List.of() : products.selectList(query
                .orderByAsc(Product::getSortOrder, Product::getId).last("LIMIT " + size + " OFFSET " + offset));
        return new Page(rows, total, (total + size - 1) / size, page, size, rootId, childId, keyword, status, choices);
    }

    public Product find(long id) {
        var row = products.selectById(id);
        if (row == null) throw new Missing();
        return row;
    }

    private String text(String raw, String field, int max, boolean required) {
        String value = raw == null ? "" : raw.strip();
        if (required && value.isEmpty()) throw new Invalid(field + "不能为空");
        if (value.codePointCount(0, value.length()) > max) throw new Invalid(field + "最多 " + max + " 个字符");
        return value;
    }

    private int number(String raw, String field) {
        try {
            int value = Integer.parseInt(raw);
            if (value >= 0) return value;
        } catch (NumberFormatException ignored) {
            // 格式错误和溢出使用同一范围提示。
        }
        throw new Invalid(field + "须为 0 至 2147483647 的整数");
    }

    private void validateSale(Long categoryId, BigDecimal price, String cover) {
        if (categoryId == null || categories.selectOne(Wrappers.<Category>lambdaQuery()
                .eq(Category::getId, categoryId).isNotNull(Category::getParentId).last("FOR SHARE")) == null)
            throw new Invalid("请选择存在的二级分类");
        if (price.signum() <= 0 || price.scale() > 2 || price.compareTo(new BigDecimal("9999999999.99")) > 0)
            throw new Invalid("价格必须大于 0，不超过 9999999999.99，最多两位小数");
        if (cover.length() > 255 || !cover.matches("(?i:images/(?:[a-z0-9_-]+/)*[a-z0-9_-]+[.](?:png|jpe?g|webp|gif))"))
            throw new Invalid("请填写 images/ 下的站内图片路径，例如 images/logo.png");
    }

    private Product readFields(Map<String, String> fields) {
        var p = new Product();
        p.setName(text(fields.get("name"), "商品名称", 120, true));
        p.setCategoryId(id(fields.get("categoryId")));
        p.setSummary(text(fields.get("summary"), "简介", 500, false));
        String description = fields.getOrDefault("description", "");
        if (description.getBytes(StandardCharsets.UTF_8).length > 65535) throw new Invalid("描述不能超过 65535 字节");
        p.setDescription(description);
        p.setSortOrder(number(fields.getOrDefault("sortOrder", "0"), "排序"));
        p.setCoverImage(text(fields.getOrDefault("coverImage", "images/logo.png"), "封面路径", 255, true));
        String price = fields.getOrDefault("price", "").strip();
        if (!price.matches("[0-9]{1,10}([.][0-9]{1,2})?")) throw new Invalid("价格最多 10 位整数和 2 位小数");
        p.setPrice(new BigDecimal(price));
        validateSale(p.getCategoryId(), p.getPrice(), p.getCoverImage());
        return p;
    }

    @Transactional
    public void create(Map<String, String> fields) {
        var p = readFields(fields);
        p.setSku(text(fields.get("sku"), "SKU", 40, true));
        p.setStock(number(fields.get("stock"), "初始库存"));
        p.setStatus("DRAFT");
        p.setVersion(0L);
        products.insert(p);
    }

    public record Restock(String sku, int quantity, int stock, long version) {}

    @Transactional
    public Restock restock(long id, String raw) {
        String input = raw == null ? "" : raw.strip();
        int quantity = number(input, "补货数量");
        if (quantity == 0) throw new Invalid("补货数量必须为正整数");

        // 直接在最新行上累加。更新持有的行锁会持续到事务提交，回读本次补货后的值。
        int updated = products.incrementStock(id, quantity);
        var product = find(id);
        if (updated != 1) throw new Invalid("补货后库存或版本超出范围，未更新库存");
        return new Restock(product.getSku(), quantity, product.getStock(), product.getVersion());
    }

    private Product current(long id, String version) {
        var p = find(id);
        if (!p.getVersion().toString().equals(version)) throw new Conflict();
        return p;
    }

    @Transactional
    public void edit(long id, Map<String, String> fields) {
        if (fields.containsKey("stock") || fields.containsKey("sku") || fields.containsKey("status"))
            throw new Invalid("编辑资料时不能修改 SKU、库存或上下架状态");
        var current = current(id, fields.get("version"));
        var p = readFields(fields);
        // 只写可编辑字段，条件更新同时校验版本，避免覆盖并发购买或取消。
        int changed = products.update(null, Wrappers.<Product>lambdaUpdate()
                .eq(Product::getId, id).eq(Product::getVersion, current.getVersion())
                .set(Product::getName, p.getName()).set(Product::getCategoryId, p.getCategoryId())
                .set(Product::getPrice, p.getPrice()).set(Product::getSortOrder, p.getSortOrder())
                .set(Product::getSummary, p.getSummary()).set(Product::getDescription, p.getDescription())
                .set(Product::getCoverImage, p.getCoverImage()).setSql("version = version + 1"));
        if (changed != 1) throw new Conflict();
    }

    @Transactional
    public void changeStatus(long id, String version, String target) {
        var p = current(id, version);
        if (!Set.of("DRAFT", "ON_SALE").contains(target) || target.equals(p.getStatus()))
            throw new Invalid("上下架操作无效");
        if ("ON_SALE".equals(target)) validateSale(p.getCategoryId(), p.getPrice(), p.getCoverImage());
        int changed = products.update(null, Wrappers.<Product>lambdaUpdate()
                .eq(Product::getId, id).eq(Product::getVersion, p.getVersion())
                .eq(Product::getStatus, p.getStatus()).set(Product::getStatus, target)
                .setSql("version = version + 1"));
        if (changed != 1) throw new Conflict();
    }
}
