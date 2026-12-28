package org.csu.mypetstore.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class AdminDatabaseIT {
    @Test
    @Transactional(readOnly = true)
    void readsSharedSchema(@Autowired JdbcTemplate db) {
        assertThat(db.queryForObject("SELECT DATABASE()", String.class)).isEqualToIgnoringCase("MyPetStore");
        assertThat(db.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+08:00");
        var tables = db.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()",
                String.class);
        assertThat(tables).contains("store_user", "category", "product", "product_image",
                "cart_item", "sales_order", "sales_order_item");
    }
}
