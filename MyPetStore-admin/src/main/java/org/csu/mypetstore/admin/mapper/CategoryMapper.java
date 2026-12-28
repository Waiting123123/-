package org.csu.mypetstore.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.csu.mypetstore.admin.entity.Category;

import java.util.List;

@Mapper
public interface CategoryMapper extends BaseMapper<Category> {
    record Row(long id, String code, String name, Long parentId, String parentName, int sortOrder) {}

    String FILTER = " WHERE LOCATE(#{keyword}, c.name) > 0 OR LOCATE(#{keyword}, c.code) > 0 ";

    @Select("SELECT COUNT(*) FROM category c" + FILTER)
    long countMatching(String keyword);

    @Select("""
            SELECT c.id, c.code, c.name, c.parent_id, p.name AS parent_name, c.sort_order
            FROM category c LEFT JOIN category p ON p.id = c.parent_id
            """ + FILTER + """
            ORDER BY COALESCE(p.sort_order,c.sort_order), COALESCE(p.id,c.id),
                     c.parent_id IS NOT NULL, c.sort_order, c.id
            LIMIT #{size} OFFSET #{offset}
            """)
    List<Row> page(String keyword, int size, long offset);

    @Select("SELECT EXISTS(SELECT 1 FROM product WHERE category_id = #{id})")
    boolean hasProducts(long id);
}
