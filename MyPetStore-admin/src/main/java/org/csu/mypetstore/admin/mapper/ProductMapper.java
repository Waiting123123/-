package org.csu.mypetstore.admin.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;
import org.csu.mypetstore.admin.entity.Product;

@Mapper
public interface ProductMapper extends BaseMapper<Product> {
    @Update("""
            UPDATE product SET stock = stock + #{quantity}, version = version + 1
            WHERE id = #{id} AND stock <= 2147483647 - #{quantity}
              AND version < 9223372036854775807 AND #{quantity} > 0
            """)
    int incrementStock(long id, int quantity);
}
