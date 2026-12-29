package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.entity.CartItem;
import org.csu.mypetstore.entity.Product;
import org.csu.mypetstore.mapper.CartItemMapper;
import org.csu.mypetstore.mapper.ProductMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class CartService {
    public record Line(CartItem item, Product product, BigDecimal subtotal, String problem) {}
    public record Cart(List<Line> lines, int quantity, BigDecimal total, boolean hasInvalid) {
        // 明细金额和订单总额均为 DECIMAL(12,2)，有效明细金额均为正数。
        private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

        public String checkoutProblem() {
            if (lines.isEmpty()) return "购物车为空，无法结算";
            if (hasInvalid) return "部分商品不可结算，请调整数量或移除后重新确认";
            if (total.compareTo(MAX_AMOUNT) > 0) return "订单金额超出上限，请减少数量或移除商品";
            return null;
        }
    }

    public static class Forbidden extends RuntimeException {}
    public static class Rejected extends RuntimeException {
        public Rejected(String reason) { super(reason); }
    }

    private final CartItemMapper items;
    private final ProductMapper products;

    public CartService(CartItemMapper items, ProductMapper products) {
        this.items = items;
        this.products = products;
    }

    public int count(long userId) {
        return items.quantitySum(userId);
    }

    @Transactional(readOnly = true)
    public Cart read(long userId) {
        var rows = items.selectList(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId).orderByDesc(CartItem::getId));
        Map<Long, Product> byId = rows.isEmpty() ? Map.of() :
                products.selectByIds(rows.stream().map(CartItem::getProductId).toList())
                        .stream().collect(Collectors.toMap(Product::getId, p -> p));
        return calculate(rows, byId);
    }

    // 下单事务与购物车写入共用账号锁，按商品 ID 升序获取行锁。
    Cart lockForCheckout(long userId) {
        lock(userId);
        var rows = items.selectList(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId).orderByDesc(CartItem::getId).last("FOR UPDATE"));
        var byId = new java.util.HashMap<Long, Product>();
        for (long id : rows.stream().map(CartItem::getProductId).sorted().toList()) {
            byId.put(id, products.selectOne(Wrappers.<Product>lambdaQuery()
                    .eq(Product::getId, id).last("FOR UPDATE")));
        }
        return calculate(rows, byId);
    }

    private Cart calculate(List<CartItem> rows, Map<Long, Product> byId) {
        var lines = rows.stream().map(row -> {
            Product product = byId.get(row.getProductId());
            String problem = problem(product, row.getQuantity());
            BigDecimal subtotal = problem == null
                    ? product.getPrice().multiply(BigDecimal.valueOf(row.getQuantity())) : null;
            return new Line(row, product, subtotal, problem);
        }).toList();
        var total = lines.stream().filter(line -> line.problem() == null)
                .map(Line::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Cart(lines, rows.stream().mapToInt(CartItem::getQuantity).sum(), total,
                lines.stream().anyMatch(line -> line.problem() != null));
    }

    private String problem(Product product, int quantity) {
        if (quantity < 1 || quantity > 99) return "商品数量超出范围";
        if (product == null || !"ON_SALE".equals(product.getStatus())) return "商品已下架或不存在";
        if (product.getStock() == 0) return "商品已售罄";
        if (quantity > product.getStock()) return "库存不足，请减少数量或移除";
        return null;
    }

    private void validate(long productId, int quantity) {
        if (quantity < 1 || quantity > 99) throw new Rejected("同一商品合计数量须为 1 至 99 件");
        Product product = products.selectOne(Wrappers.<Product>lambdaQuery()
                .eq(Product::getId, productId).last("FOR SHARE"));
        String reason = problem(product, quantity);
        if (reason != null) throw new Rejected(reason);
    }

    private void lock(long userId) {
        if (items.lockCustomer(userId) == null) throw new Forbidden();
    }

    @Transactional
    public void add(long userId, long productId, int quantity) {
        lock(userId);
        if (quantity < 1 || quantity > 99) throw new Rejected("数量须为 1 至 99 件");
        var rows = items.selectList(Wrappers.<CartItem>lambdaQuery()
                .eq(CartItem::getUserId, userId).last("FOR UPDATE"));
        for (var row : rows) {
            if (row.getProductId() == productId) {
                change(row, row.getQuantity() + quantity);
                return;
            }
        }
        if (rows.size() >= 20) throw new Rejected("购物车最多容纳 20 种商品");
        validate(productId, quantity);
        CartItem row = new CartItem();
        row.setUserId(userId);
        row.setProductId(productId);
        row.setQuantity(quantity);
        items.insert(row);
    }

    private Rejected stale() {
        return new Rejected("购物车已变化，请刷新后重试");
    }

    private CartItem owned(long userId, long id, long version) {
        lock(userId);
        CartItem row = items.selectById(id);
        if (row == null) throw stale();
        if (row.getUserId() != userId) throw new Forbidden();
        if (row.getVersion() != version) throw stale();
        return row;
    }

    private void change(CartItem row, int quantity) {
        validate(row.getProductId(), quantity);
        int changed = items.update(null, Wrappers.<CartItem>lambdaUpdate()
                .eq(CartItem::getId, row.getId()).eq(CartItem::getUserId, row.getUserId())
                .eq(CartItem::getVersion, row.getVersion())
                .set(CartItem::getQuantity, quantity).set(CartItem::getVersion, row.getVersion() + 1));
        if (changed != 1) throw stale();
    }

    @Transactional
    public void update(long userId, long id, long version, int quantity) {
        change(owned(userId, id, version), quantity);
    }

    @Transactional
    public void remove(long userId, long id, long version) {
        owned(userId, id, version);
        if (items.delete(Wrappers.<CartItem>lambdaQuery().eq(CartItem::getId, id)
                .eq(CartItem::getUserId, userId).eq(CartItem::getVersion, version)) != 1) throw stale();
    }
}
