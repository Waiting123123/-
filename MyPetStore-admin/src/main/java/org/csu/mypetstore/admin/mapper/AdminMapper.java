package org.csu.mypetstore.admin.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Options;

@Mapper
public interface AdminMapper {
    record Credentials(long id, String passwordHash) {}

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            SELECT id, password_hash AS passwordHash FROM store_user
            WHERE username = #{username} AND role = 'ADMIN' AND status = 'ENABLED'
            """)
    Credentials credentials(String username);

    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("""
            SELECT display_name FROM store_user
            WHERE id = #{id} AND role = 'ADMIN' AND status = 'ENABLED'
            """)
    String enabledName(long id);
}
