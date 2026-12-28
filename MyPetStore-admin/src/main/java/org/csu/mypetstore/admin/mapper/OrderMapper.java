package org.csu.mypetstore.admin.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderMapper {
    record Summary(long id, String orderNo, String username, String displayName, String status,
                   BigDecimal totalAmount, LocalDateTime createdAt) {}

    record Header(long id, String orderNo, long userId, String username, String displayName,
                  String status, BigDecimal totalAmount, String receiverName, String receiverPhone,
                  String receiverAddress, LocalDateTime createdAt, String paymentMethod, String paymentNo,
                  LocalDateTime paidAt, LocalDateTime cancelledAt, LocalDateTime shippedAt,
                  LocalDateTime completedAt) {}

    record Line(long productId, String skuSnapshot, String productNameSnapshot, String coverImageSnapshot,
                BigDecimal unitPrice, int quantity, BigDecimal lineAmount) {}

    @Update("""
            UPDATE sales_order SET status = 'SHIPPED', shipped_at = CURRENT_TIMESTAMP
            WHERE id = #{id} AND status = 'PAID' AND paid_at IS NOT NULL AND shipped_at IS NULL
            """)
    int ship(long id);

    String FILTER = """
            <where>
              <if test="orderNo != ''">o.order_no = #{orderNo}</if>
              <if test="status != 'ALL'">AND o.status = #{status}</if>
            </where>
            """;

    @Select("<script>SELECT COUNT(*) FROM sales_order o " + FILTER + "</script>")
    long count(String orderNo, String status);

    @Select("""
            <script>
            SELECT o.id, o.order_no, u.username, u.display_name, o.status, o.total_amount, o.created_at
            FROM sales_order o JOIN store_user u ON u.id = o.user_id
            """ + FILTER + """
            ORDER BY o.created_at DESC, o.id DESC LIMIT #{size} OFFSET #{offset}
            </script>
            """)
    List<Summary> page(String orderNo, String status, int size, long offset);

    @Select("""
            SELECT o.id, o.order_no, o.user_id, u.username, u.display_name, o.status, o.total_amount,
                   o.receiver_name, o.receiver_phone, o.receiver_address, o.created_at,
                   o.payment_method, o.payment_no, o.paid_at, o.cancelled_at, o.shipped_at, o.completed_at
            FROM sales_order o JOIN store_user u ON u.id = o.user_id WHERE o.id = #{id}
            """)
    Header header(long id);

    @Select("""
            SELECT product_id, sku_snapshot, product_name_snapshot, cover_image_snapshot,
                   unit_price, quantity, line_amount
            FROM sales_order_item WHERE order_id = #{id} ORDER BY id
            """)
    List<Line> lines(long id);
}
