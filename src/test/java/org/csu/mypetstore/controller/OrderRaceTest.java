package org.csu.mypetstore.controller;

import org.csu.mypetstore.service.CartService;
import org.csu.mypetstore.service.OrderService;
import org.csu.mypetstore.service.OrderService.Shipping;
import org.csu.mypetstore.service.OrderService.Snapshot;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

// Commits real transactions. Only run on a disposable copy of the teaching database.
@SpringBootTest(properties = "spring.sql.init.mode=never")
@ActiveProfiles("dev")
@EnabledIfEnvironmentVariable(named = "ORDER_RACE_TEST", matches = "true")
class OrderRaceTest {
    @Autowired CartService carts;
    @Autowired OrderService orders;
    @Autowired JdbcTemplate db;
    private final Shipping shipping = new Shipping("测试", "123", "长沙");

    @BeforeEach
    void prepare() {
        assertThat(db.queryForObject("select database()", String.class)).matches("mp_order_test_[a-z0-9]+");
        db.update("delete from cart_item where user_id in (1,2)");
        db.update("update product set stock=1 where id=6");
        carts.add(1, 6, 1);
    }

    @AfterEach
    void restoreDemoStock() {
        if (db.queryForObject("select database()", String.class).matches("mp_order_test_[a-z0-9]+")) {
            db.update("update product set stock=1 where id=6");
        }
    }

    private Snapshot snapshot(long id) {
        return new Snapshot(id, "token", OrderService.entries(carts.read(id)));
    }

    private int count(String sql) {
        return db.queryForObject(sql, Integer.class);
    }

    private void race(long second) throws Exception {
        int before = count("select count(*) from sales_order");
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.Stream.of(snapshot(1), snapshot(second))
                    .map(s -> pool.submit(() -> {
                        gate.await(5, TimeUnit.SECONDS);
                        try {
                            orders.place(s.userId(), s, "token", shipping);
                            return 1;
                        } catch (CartService.Rejected ex) {
                            return 0;
                        }
                    })).toList();
            assertThat(tasks.getFirst().get(15, TimeUnit.SECONDS) + tasks.getLast().get(15, TimeUnit.SECONDS))
                    .isEqualTo(1);
        }
        assertThat(count("select count(*) from sales_order")).isEqualTo(before + 1);
        assertThat(count("select stock from product where id=6")).isZero();
        assertThat(carts.count(1) + carts.count(2)).isEqualTo(second == 1 ? 0 : 1);
    }

    @Test
    void staleSnapshotCannotBuyChangedCartOrPrice() {
        var initial = snapshot(1);
        int before = count("select count(*) from sales_order");
        db.update("update product set price=price+1 where id=6");
        try {
            assertThatThrownBy(() -> orders.place(1, initial, "token", shipping))
                    .isInstanceOf(CartService.Rejected.class);
        } finally {
            db.update("update product set price=price-1 where id=6");
        }
        carts.add(1, 4, 1);
        assertThatThrownBy(() -> orders.place(1, initial, "token", shipping))
                .isInstanceOf(CartService.Rejected.class);
        assertThat(count("select count(*) from sales_order")).isEqualTo(before);
        assertThat(carts.count(1)).isEqualTo(2);
    }

    @Test
    void concurrentAddsMergeAndRejectStaleVersion() throws Exception {
        var gate = new CyclicBarrier(2);
        Callable<Void> add = () -> {
            gate.await(5, TimeUnit.SECONDS);
            carts.add(1, 4, 1);
            return null;
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(add);
            var second = pool.submit(add);
            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        }
        var rows = carts.read(1).lines().stream().filter(l -> l.product().getId() == 4).toList();
        assertThat(rows).hasSize(1);
        var item = rows.getFirst().item();
        assertThat(item.getQuantity()).isEqualTo(2);
        assertThat(item.getVersion()).isOne();
        assertThatThrownBy(() -> carts.update(1, item.getId(), 0, 1)).isInstanceOf(CartService.Rejected.class);
        assertThat(carts.count(1)).isEqualTo(3);
    }

    private void assertNoPurchase(Snapshot initial, String reason) {
        String products = "select id,stock,version from product where id in (4,6) order by id";
        var before = db.queryForList(products);
        int headers = count("select count(*) from sales_order");
        int lines = count("select count(*) from sales_order_item");
        assertThatThrownBy(() -> orders.place(1, initial, "token", shipping))
                .isInstanceOf(CartService.Rejected.class).hasMessageContaining(reason);
        assertThat(count("select count(*) from sales_order")).isEqualTo(headers);
        assertThat(count("select count(*) from sales_order_item")).isEqualTo(lines);
        assertThat(db.queryForList(products)).isEqualTo(before);
        assertThat(snapshot(1)).isEqualTo(initial);
    }

    @Test
    void oneUnavailableLineRejectsEntireOrder() {
        carts.add(1, 4, 2);
        var initial = snapshot(1);
        try {
            db.update("update product set stock=0 where id=6");
            assertNoPurchase(initial, "不可结算");
            db.update("update product set stock=1,status='DRAFT' where id=6");
            assertNoPurchase(initial, "不可结算");
        } finally {
            db.update("update product set stock=1,status='ON_SALE' where id=6");
        }
    }

    @Test
    void rejectAmountOverflowAndKeepHistoricalPricesAfterCatalogChanges() {
        var original = carts.read(1).lines().getFirst().product();
        try {
            db.update("update product set price=9999999999.99 where id=6");
            assertThat(carts.read(1).checkoutProblem()).isNull();
            carts.add(1, 4, 1);
            assertNoPurchase(snapshot(1), "金额超出");
            db.update("update product set price=? where id=6", original.getPrice());
            var total = carts.read(1).total();
            long id = orders.place(1, snapshot(1), "token", shipping);
            db.update("update product set name='Changed',cover_image='images/logo.png',price=0.01,status='DRAFT' where id=6");
            assertThat(orders.pay(1, id, OrderService.Simulation.SUCCESS)).isEqualTo(OrderService.PaymentResult.PAID);
            var receipt = orders.receipt(1, id);
            assertThat(receipt.order().getTotalAmount()).isEqualByComparingTo(total);
            var row = receipt.lines().stream().filter(l -> l.getProductId() == 6).findFirst().orElseThrow();
            assertThat(row.getProductNameSnapshot()).isEqualTo(original.getName());
            assertThat(row.getCoverImageSnapshot()).isEqualTo(original.getCoverImage());
            assertThat(row.getUnitPrice()).isEqualByComparingTo(original.getPrice());
        } finally {
            db.update("update product set name=?,cover_image=?,price=?,status='ON_SALE' where id=6",
                    original.getName(), original.getCoverImage(), original.getPrice());
        }
    }

    @Test
    void restorationOverflowRollsBackEarlierLine() {
        carts.add(1, 4, 2);
        long id = orders.place(1, snapshot(1), "token", shipping);
        db.update("update product set stock=2147483647 where id=6");
        String query = "select id,stock,version from product where id in (4,6) order by id";
        var before = db.queryForList(query);
        assertThatThrownBy(() -> orders.cancel(1, id)).isInstanceOf(OrderService.StockRestoreConflict.class);
        assertThat(db.queryForList(query)).isEqualTo(before);
        var order = orders.receipt(1, id).order();
        assertThat(order.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(order.getCancelledAt()).isNull();
        db.update("update product set stock=0 where id=6");
        assertThat(orders.cancel(1, id)).isEqualTo(OrderService.CancelResult.CANCELLED);
    }

    @Test
    void sameCartOnlyOnce() throws Exception {
        race(1);
    }

    @Test
    void lastUnitOnlyOnce() throws Exception {
        carts.add(2, 6, 1);
        race(2);
    }

    @Test
    void failureDuringCleanupRollsBackAllWrites() {
        carts.add(1, 4, 2);
        var initial = snapshot(1);
        int headers = count("select count(*) from sales_order");
        int lines = count("select count(*) from sales_order_item");
        int stock = count("select stock from product where id=4");
        var versions = db.queryForList("select id,version from product where id in (4,6) order by id");
        db.execute("CREATE TRIGGER fail_cleanup BEFORE DELETE ON cart_item FOR EACH ROW "
                + "BEGIN IF OLD.product_id=6 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='rollback test'; END IF; END");
        try {
            assertThatThrownBy(() -> orders.place(1, initial, "token", shipping))
                    .hasStackTraceContaining("rollback test");
        } finally {
            db.execute("DROP TRIGGER fail_cleanup");
        }
        assertThat(count("select count(*) from sales_order")).isEqualTo(headers);
        assertThat(count("select count(*) from sales_order_item")).isEqualTo(lines);
        assertThat(count("select stock from product where id=4")).isEqualTo(stock);
        assertThat(db.queryForList("select id,version from product where id in (4,6) order by id")).isEqualTo(versions);
        assertThat(count("select stock from product where id=6")).isOne();
        assertThat(snapshot(1)).isEqualTo(initial);
    }

    @Test
    void simultaneousCancellationRestoresEachProductOnce() throws Exception {
        carts.add(1, 4, 2);
        long id = orders.place(1, snapshot(1), "token", shipping);
        db.update("update product set status='DRAFT',version=version+1 where id=6");
        try {
            int stock = count("select stock from product where id=4");
            int version = count("select version from product where id=4");
            int draftVersion = count("select version from product where id=6");
            var gate = new CyclicBarrier(2);
            Callable<OrderService.CancelResult> cancel = () -> {
                gate.await(5, TimeUnit.SECONDS);
                return orders.cancel(1, id);
            };
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(cancel);
                var second = pool.submit(cancel);
                assertThat(java.util.List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(OrderService.CancelResult.CANCELLED,
                                OrderService.CancelResult.ALREADY_CANCELLED);
            }
            assertThat(count("select stock from product where id=4")).isEqualTo(stock + 2);
            assertThat(count("select version from product where id=4")).isEqualTo(version + 1);
            assertThat(count("select stock from product where id=6 and status='DRAFT'")).isOne();
            assertThat(count("select version from product where id=6")).isEqualTo(draftVersion + 1);
            assertThat(carts.count(1)).isZero();
        } finally {
            db.update("update product set status='ON_SALE' where id=6");
        }
    }

    @Test
    void cancellationFailureRollsBackFirstRestorationAndOrder() {
        carts.add(1, 4, 2);
        long id = orders.place(1, snapshot(1), "token", shipping);
        String query = "select id,stock,version from product where id in (4,6) order by id";
        var before = db.queryForList(query);
        db.execute("CREATE TRIGGER fail_restore BEFORE UPDATE ON product FOR EACH ROW "
                + "BEGIN IF OLD.id=6 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='restore failed'; END IF; END");
        try {
            assertThatThrownBy(() -> orders.cancel(1, id)).hasStackTraceContaining("restore failed");
        } finally {
            db.execute("DROP TRIGGER fail_restore");
        }
        var order = orders.receipt(1, id).order();
        assertThat(order.getStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(order.getCancelledAt()).isNull();
        assertThat(db.queryForList(query)).isEqualTo(before);
        // 故障解除后可正常重试，并释放测试订单占用的库存。
        assertThat(orders.cancel(1, id)).isEqualTo(OrderService.CancelResult.CANCELLED);
    }

    @Test
    void paymentAndCancellationAreMutuallyExclusive() throws Exception {
        long id = orders.place(1, snapshot(1), "token", shipping);
        int version = count("select version from product where id=6");
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var pay = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return orders.pay(1, id, OrderService.Simulation.SUCCESS);
            });
            var cancel = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return orders.cancel(1, id);
            });
            var payment = pay.get(15, TimeUnit.SECONDS);
            var cancellation = cancel.get(15, TimeUnit.SECONDS);
            var order = orders.receipt(1, id).order();
            if (payment == OrderService.PaymentResult.PAID) {
                assertThat(cancellation).isEqualTo(OrderService.CancelResult.NOT_PENDING);
                assertThat(order.getStatus()).isEqualTo("PAID");
                assertThat(order.getPaymentNo()).isNotBlank();
                assertThat(order.getPaidAt()).isNotNull();
                assertThat(order.getCancelledAt()).isNull();
                assertThat(count("select stock from product where id=6")).isZero();
                assertThat(count("select version from product where id=6")).isEqualTo(version);
            } else {
                assertThat(payment).isEqualTo(OrderService.PaymentResult.NOT_PENDING);
                assertThat(cancellation).isEqualTo(OrderService.CancelResult.CANCELLED);
                assertThat(order.getStatus()).isEqualTo("CANCELLED");
                assertThat(order.getPaymentNo()).isNull();
                assertThat(order.getPaidAt()).isNull();
                assertThat(order.getCancelledAt()).isNotNull();
                assertThat(count("select stock from product where id=6")).isOne();
                assertThat(count("select version from product where id=6")).isEqualTo(version + 1);
            }
        }
    }

    @Test
    void simultaneousReceiptsOnlyCompleteOnce() throws Exception {
        long id = orders.place(1, snapshot(1), "token", shipping);
        assertThat(orders.pay(1, id, OrderService.Simulation.SUCCESS)).isEqualTo(OrderService.PaymentResult.PAID);
        assertThat(db.update("UPDATE sales_order SET status='SHIPPED', shipped_at=NOW() WHERE id=? AND status='PAID'", id))
                .isOne();
        var gate = new CyclicBarrier(2);
        Callable<OrderService.ReceiptResult> confirm = () -> {
            gate.await(5, TimeUnit.SECONDS);
            return orders.confirmReceipt(1, id);
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(confirm);
            var second = pool.submit(confirm);
            assertThat(java.util.List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(OrderService.ReceiptResult.COMPLETED, OrderService.ReceiptResult.ALREADY_COMPLETED);
        }
        var order = orders.receipt(1, id).order();
        assertThat(order.getCompletedAt()).isAfterOrEqualTo(order.getShippedAt());
        assertThat(count("select stock from product where id=6")).isZero();
    }

    @Test
    void simultaneousPaymentsOnlySucceedOnce() throws Exception {
        long id = orders.place(1, snapshot(1), "token", shipping);
        var gate = new CyclicBarrier(2);
        Callable<OrderService.PaymentResult> pay = () -> {
            gate.await(5, TimeUnit.SECONDS);
            return orders.pay(1, id, OrderService.Simulation.SUCCESS);
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(pay);
            var second = pool.submit(pay);
            assertThat(java.util.List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(OrderService.PaymentResult.PAID, OrderService.PaymentResult.ALREADY_PAID);
        }
        assertThat(orders.receipt(1, id).order().getPaymentNo()).isNotBlank();
        assertThat(count("select stock from product where id=6")).isZero();
    }
}
