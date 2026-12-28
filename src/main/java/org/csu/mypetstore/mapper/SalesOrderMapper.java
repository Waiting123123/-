package org.csu.mypetstore.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.List;
import org.csu.mypetstore.entity.SalesOrder;

@Mapper
public interface SalesOrderMapper extends BaseMapper<SalesOrder> {
    record StatusCount(String status, long amount) {}

    @Select("SELECT status, COUNT(*) AS amount FROM sales_order WHERE user_id = #{userId} GROUP BY status")
    List<StatusCount> counts(long userId);
}
