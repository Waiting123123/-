package org.csu.mypetstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.csu.mypetstore.entity.CartItem;

@Mapper
public interface CartItemMapper extends BaseMapper<CartItem> {
    @Select("SELECT COALESCE(SUM(quantity),0) FROM cart_item WHERE user_id = #{userId}")
    int quantitySum(long userId);

    @Select("SELECT id FROM store_user WHERE id = #{userId} AND role='CUSTOMER' AND status='ENABLED' FOR UPDATE")
    Long lockCustomer(long userId);
}
