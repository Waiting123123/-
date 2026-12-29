package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.entity.*;
import org.csu.mypetstore.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;
import java.util.UUID;

@Service
public class OrderService {
    private final CartService carts;
    private final SalesOrderMapper orders;
    private final SalesOrderItemMapper details;
    private final ProductMapper products;
    private final CartItemMapper items;

    public OrderService(CartService carts, SalesOrderMapper orders, SalesOrderItemMapper details,
                        ProductMapper products, CartItemMapper items) {
        this.carts = carts;
        this.orders = orders;
        this.details = details;
        this.products = products;
        this.items = items;
    }

    public record Entry(long itemId, long productId, int quantity, long version, BigDecimal price) {}
    public record Snapshot(long userId, String token, List<Entry> entries) {}

    public record Shipping(String recipient, String phone, String address) {
        private static boolean valid(String text, int max) {
            return !text.isBlank() && text.codePointCount(0, text.length()) <= max;
        }

        public String error() {
            if (!valid(recipient, 50)) return "收货人须为 1 至 50 个字符";
            if (!valid(phone, 30)) return "联系电话须为 1 至 30 个字符";
            if (!valid(address, 255)) return "详细地址须为 1 至 255 个字符";
            return null;
        }

        public Shipping validFields() {
            return new Shipping(valid(recipient, 50) ? recipient : "",
                    valid(phone, 30) ? phone : "", valid(address, 255) ? address : "");
        }
    }

    public static List<Entry> entries(CartService.Cart cart) {
        return cart.lines().stream().map(line -> new Entry(line.item().getId(),
                line.item().getProductId(), line.item().getQuantity(), line.item().getVersion(),
                line.product().getPrice())).toList();
    }

    private void requireOne(int count) {
        if (count != 1) throw new CartService.Rejected("下单失败，请重新核对购物车与库存");
    }

    @Transactional
    public long place(long userId, Snapshot snapshot, String token, Shipping shipping) {
        if (shipping.error() != null) throw new CartService.Rejected(shipping.error());
        if (snapshot == null || snapshot.userId() != userId || !snapshot.token().equals(token)) {
            throw new CartService.Rejected("确认已失效，请重新确认");
        }
        var cart = carts.lockForCheckout(userId);
        String problem = cart.checkoutProblem();
        if (problem != null) throw new CartService.Rejected(problem);
        if (!snapshot.entries().equals(entries(cart))) {
            throw new CartService.Rejected("购物车、价格或库存已变化，请重新确认");
        }

        SalesOrder order = new SalesOrder();
        order.setOrderNo("MP" + UUID.randomUUID().toString().replace("-", ""));
        order.setUserId(userId);
        order.setStatus("PENDING_PAYMENT");
        order.setTotalAmount(cart.total());
        order.setReceiverName(shipping.recipient());
        order.setReceiverPhone(shipping.phone());
        order.setReceiverAddress(shipping.address());
        requireOne(orders.insert(order));

        for (var line : cart.lines()) {
            var product = line.product();
            int quantity = line.item().getQuantity();
            SalesOrderItem detail = new SalesOrderItem();
            detail.setOrderId(order.getId());
            detail.setProductId(product.getId());
            detail.setSkuSnapshot(product.getSku());
            detail.setProductNameSnapshot(product.getName());
            detail.setCoverImageSnapshot(product.getCoverImage());
            detail.setUnitPrice(product.getPrice());
            detail.setQuantity(quantity);
            detail.setLineAmount(line.subtotal());
            requireOne(details.insert(detail));
            requireOne(products.update(null, Wrappers.<Product>lambdaUpdate()
                    .eq(Product::getId, product.getId()).eq(Product::getStatus, "ON_SALE")
                    .ge(Product::getStock, quantity)
                    .setSql("stock = stock - {0}, version = version + 1", quantity)));
            requireOne(items.delete(Wrappers.<CartItem>lambdaQuery()
                    .eq(CartItem::getId, line.item().getId()).eq(CartItem::getUserId, userId)
                    .eq(CartItem::getVersion, line.item().getVersion())));
        }
        return order.getId();
    }

    // 支付、取消和确认收货先锁同一行，等待方按最新已提交状态决定能否操作。
    private SalesOrder lockOrder(long userId, long orderId) {
        return orders.selectOne(Wrappers.<SalesOrder>lambdaQuery()
                .eq(SalesOrder::getId, orderId).eq(SalesOrder::getUserId, userId).last("FOR UPDATE"));
    }

    public enum ReceiptResult { COMPLETED, ALREADY_COMPLETED, NOT_SHIPPED, FORBIDDEN }

    @Transactional
    public ReceiptResult confirmReceipt(long userId, long orderId) {
        var order = lockOrder(userId, orderId);
        if (order == null) return ReceiptResult.FORBIDDEN;
        if ("COMPLETED".equals(order.getStatus())) return ReceiptResult.ALREADY_COMPLETED;
        if (!"SHIPPED".equals(order.getStatus())) return ReceiptResult.NOT_SHIPPED;

        int changed = orders.update(null, Wrappers.<SalesOrder>lambdaUpdate()
                .eq(SalesOrder::getId, orderId).eq(SalesOrder::getUserId, userId)
                .eq(SalesOrder::getStatus, "SHIPPED").isNull(SalesOrder::getCompletedAt)
                .set(SalesOrder::getStatus, "COMPLETED")
                .setSql("completed_at = CURRENT_TIMESTAMP"));
        if (changed != 1) throw new IllegalStateException("确认收货状态更新失败");
        return ReceiptResult.COMPLETED;
    }

    public enum Simulation { SUCCESS, FAILURE }
    public enum PaymentResult { PAID, FAILED, ALREADY_PAID, NOT_PENDING, FORBIDDEN }

    @Transactional
    public PaymentResult pay(long userId, long orderId, Simulation outcome) {
        var order = lockOrder(userId, orderId);
        if (order == null) return PaymentResult.FORBIDDEN;
        if ("PAID".equals(order.getStatus())) return PaymentResult.ALREADY_PAID;
        if (!"PENDING_PAYMENT".equals(order.getStatus())) return PaymentResult.NOT_PENDING;
        if (outcome != Simulation.SUCCESS) return PaymentResult.FAILED;

        String voucher = "MOCK" + UUID.randomUUID().toString().replace("-", "");
        int changed = orders.update(null, Wrappers.<SalesOrder>lambdaUpdate()
                .eq(SalesOrder::getId, orderId).eq(SalesOrder::getUserId, userId)
                .eq(SalesOrder::getStatus, "PENDING_PAYMENT")
                .set(SalesOrder::getStatus, "PAID")
                .set(SalesOrder::getPaymentMethod, "MOCK")
                .set(SalesOrder::getPaymentNo, voucher)
                .setSql("paid_at = CURRENT_TIMESTAMP"));
        if (changed != 1) throw new IllegalStateException("支付状态更新失败");
        return PaymentResult.PAID;
    }

    public enum CancelResult { CANCELLED, ALREADY_CANCELLED, NOT_PENDING, FORBIDDEN }
    public static class StockRestoreConflict extends RuntimeException {}

    @Transactional
    public CancelResult cancel(long userId, long orderId) {
        var order = lockOrder(userId, orderId);
        if (order == null) return CancelResult.FORBIDDEN;
        if ("CANCELLED".equals(order.getStatus())) return CancelResult.ALREADY_CANCELLED;
        if (!"PENDING_PAYMENT".equals(order.getStatus())) return CancelResult.NOT_PENDING;

        var lines = details.selectList(Wrappers.<SalesOrderItem>lambdaQuery()
                .eq(SalesOrderItem::getOrderId, orderId).orderByAsc(SalesOrderItem::getProductId));
        if (lines.isEmpty()) throw new IllegalStateException("订单缺少明细");
        int changed = orders.update(null, Wrappers.<SalesOrder>lambdaUpdate()
                .eq(SalesOrder::getId, orderId).eq(SalesOrder::getUserId, userId)
                .eq(SalesOrder::getStatus, "PENDING_PAYMENT")
                .set(SalesOrder::getStatus, "CANCELLED").setSql("cancelled_at = CURRENT_TIMESTAMP"));
        if (changed != 1) throw new IllegalStateException("订单取消状态更新失败");

        // 与下单保持相同商品锁顺序，增量恢复，不改动商品上下架状态。
        for (var line : lines) {
            int restored = products.update(null, Wrappers.<Product>lambdaUpdate()
                    .eq(Product::getId, line.getProductId())
                    .le(Product::getStock, Integer.MAX_VALUE - line.getQuantity())
                    .setSql("stock = stock + {0}, version = version + 1", line.getQuantity()));
            if (restored != 1) throw new StockRestoreConflict();
        }
        return CancelResult.CANCELLED;
    }

    public record Page(List<Receipt> rows, Map<String, Long> counts, long total, long pages) {}

    @Transactional(readOnly = true)
    public Page list(long userId, String status, String orderNo, int page, int pageSize) {
        var counts = new HashMap<String, Long>();
        for (var count : orders.counts(userId)) counts.put(count.status(), count.amount());
        counts.put("ALL", counts.values().stream().mapToLong(Long::longValue).sum());
        var query = Wrappers.<SalesOrder>lambdaQuery().eq(SalesOrder::getUserId, userId)
                .eq(!"ALL".equals(status), SalesOrder::getStatus, status)
                .eq(!orderNo.isEmpty(), SalesOrder::getOrderNo, orderNo);
        long total = orders.selectCount(query);
        long pages = (total + pageSize - 1) / pageSize;
        if (page > pages) return new Page(List.of(), counts, total, pages);

        long offset = (long) (page - 1) * pageSize;
        var headers = orders.selectList(query.orderByDesc(SalesOrder::getCreatedAt)
                .orderByDesc(SalesOrder::getId).last("LIMIT " + pageSize + " OFFSET " + offset));
        var lines = details.selectList(Wrappers.<SalesOrderItem>lambdaQuery()
                .in(SalesOrderItem::getOrderId, headers.stream().map(SalesOrder::getId).toList())
                .orderByAsc(SalesOrderItem::getId)).stream().collect(Collectors.groupingBy(SalesOrderItem::getOrderId));
        var rows = headers.stream().map(order -> new Receipt(order, lines.get(order.getId()))).toList();
        return new Page(rows, counts, total, pages);
    }

    public record Receipt(SalesOrder order, List<SalesOrderItem> lines) {
        public int quantity() {
            return lines.stream().mapToInt(SalesOrderItem::getQuantity).sum();
        }
    }

    @Transactional(readOnly = true)
    public Receipt receipt(long userId, long id) {
        var order = orders.selectOne(Wrappers.<SalesOrder>lambdaQuery()
                .eq(SalesOrder::getUserId, userId).eq(SalesOrder::getId, id));
        if (order == null) return null;
        return new Receipt(order, details.selectList(Wrappers.<SalesOrderItem>lambdaQuery()
                .eq(SalesOrderItem::getOrderId, id).orderByAsc(SalesOrderItem::getId)));
    }
}
