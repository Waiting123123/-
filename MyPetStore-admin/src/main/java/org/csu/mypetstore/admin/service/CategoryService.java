package org.csu.mypetstore.admin.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.admin.entity.Category;
import org.csu.mypetstore.admin.mapper.CategoryMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CategoryService {
    private final CategoryMapper categories;

    public CategoryService(CategoryMapper categories) {
        this.categories = categories;
    }

    public static class Invalid extends RuntimeException {
        public Invalid(String reason) { super(reason); }
    }
    public static class Missing extends RuntimeException {}
    public record Page(List<CategoryMapper.Row> rows, long total, long pages) {}

    @Transactional(readOnly = true)
    public Page list(String keyword, int page, int size) {
        if (keyword.codePointCount(0, keyword.length()) > 50) throw new Invalid("搜索内容最多 50 个字符");
        if (size < 1 || size > 50) throw new Invalid("每页条数须在 1 至 50 之间");
        long total = categories.countMatching(keyword);
        long offset = (long) (page - 1) * size;
        return new Page(offset >= total ? List.of() : categories.page(keyword, size, offset),
                total, (total + size - 1) / size);
    }

    public List<Category> roots() {
        return categories.selectList(Wrappers.<Category>lambdaQuery().isNull(Category::getParentId)
                .orderByAsc(Category::getSortOrder, Category::getId));
    }

    public Category find(long id) {
        Category row = categories.selectById(id);
        if (row == null) throw new Missing();
        return row;
    }

    private Category lock(long id) {
        Category row = categories.selectOne(Wrappers.<Category>lambdaQuery()
                .eq(Category::getId, id).last("FOR UPDATE"));
        if (row == null) throw new Missing();
        return row;
    }

    private String text(String raw, int max, String field) {
        String value = raw.strip();
        if (value.isEmpty() || value.codePointCount(0, value.length()) > max)
            throw new Invalid(field + "必填且最多 " + max + " 个字符");
        return value;
    }

    private void validate(Category row, String name, String sort) {
        row.setName(text(name, 50, "分类名称"));
        try {
            row.setSortOrder(Integer.parseInt(sort.strip()));
        } catch (NumberFormatException ex) {
            throw new Invalid("排序须为非负整数，最大为 2147483647");
        }
        if (row.getSortOrder() < 0) throw new Invalid("排序不能为负数");
        var siblings = Wrappers.<Category>lambdaQuery().eq(Category::getName, row.getName())
                .ne(row.getId() != null, Category::getId, row.getId());
        if (row.getParentId() == null) siblings.isNull(Category::getParentId);
        else siblings.eq(Category::getParentId, row.getParentId());
        if (categories.exists(siblings)) throw new Invalid("同一父分类下已存在该名称");
    }

    @Transactional
    public void create(String code, String name, String parentId, String sort) {
        Category row = new Category();
        row.setCode(text(code, 32, "分类编码"));
        if (!parentId.isBlank()) {
            long id;
            try {
                id = Long.parseLong(parentId);
            } catch (NumberFormatException ex) {
                throw new Invalid("父分类编号无效");
            }
            var parent = categories.selectOne(Wrappers.<Category>lambdaQuery()
                    .eq(Category::getId, id).last("FOR SHARE"));
            if (parent == null || parent.getParentId() != null)
                throw new Invalid("父分类必须是存在的一级分类");
            row.setParentId(id);
        }
        validate(row, name, sort);
        if (categories.exists(Wrappers.<Category>lambdaQuery().eq(Category::getCode, row.getCode())))
            throw new Invalid("分类编码已存在");
        categories.insert(row);
    }

    @Transactional
    public void edit(long id, String name, String sort) {
        var row = lock(id);
        validate(row, name, sort);
        categories.update(null, Wrappers.<Category>lambdaUpdate().eq(Category::getId, id)
                .set(Category::getName, row.getName()).set(Category::getSortOrder, row.getSortOrder()));
    }

    @Transactional
    public void delete(long id) {
        lock(id);
        if (categories.exists(Wrappers.<Category>lambdaQuery().eq(Category::getParentId, id)))
            throw new Invalid("该分类还有子分类，不能删除");
        if (categories.hasProducts(id)) throw new Invalid("该分类存在商品引用，包括下架商品，不能删除");
        categories.deleteById(id);
    }
}
