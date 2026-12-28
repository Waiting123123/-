package org.csu.mypetstore.admin.mapper;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface ProductImageMapper {
    record Photo(long id, String imagePath, String altText, int sortOrder) {}

    @Select("""
            SELECT id, image_path, alt_text, sort_order FROM product_image
            WHERE product_id = #{productId} ORDER BY sort_order, id
            """)
    List<Photo> list(long productId);

    @Insert("""
            INSERT INTO product_image(product_id, image_path, alt_text, sort_order)
            VALUES(#{productId}, #{path}, #{alt}, #{sort})
            """)
    int insert(long productId, String path, String alt, int sort);

    @Update("""
            UPDATE product_image SET image_path=#{path}, alt_text=#{alt}, sort_order=#{sort}
            WHERE id=#{imageId} AND product_id=#{productId}
            """)
    int update(long productId, long imageId, String path, String alt, int sort);

    @Delete("DELETE FROM product_image WHERE id=#{imageId} AND product_id=#{productId}")
    int delete(long productId, long imageId);
}
