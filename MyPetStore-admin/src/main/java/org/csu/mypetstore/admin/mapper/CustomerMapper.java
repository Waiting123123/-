package org.csu.mypetstore.admin.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CustomerMapper {
    record Customer(long id, String username, String displayName, String status) {}

    String FILTER = """
            WHERE role = 'CUSTOMER'
              AND (#{username} = '' OR LOCATE(#{username}, username) > 0)
              AND (#{status} = 'ALL' OR status = #{status})
            """;

    @Select("SELECT COUNT(*) FROM store_user " + FILTER)
    long count(String username, String status);

    @Select("SELECT id, username, display_name, status FROM store_user " + FILTER
            + "ORDER BY id LIMIT #{size} OFFSET #{offset}")
    List<Customer> page(String username, String status, int size, long offset);

    @Select("SELECT status FROM store_user WHERE id = #{id} AND role = 'CUSTOMER' FOR UPDATE")
    String lockStatus(long id);

    // DATETIME 精度为秒，短时间内连续启停也必须使旧登录标记失效。
    @Update("""
            UPDATE store_user SET status = #{target},
                   updated_at = GREATEST(CURRENT_TIMESTAMP, updated_at + INTERVAL 1 SECOND)
            WHERE id = #{id} AND role = 'CUSTOMER' AND status <> #{target}
            """)
    int changeStatus(long id, String target);
}
