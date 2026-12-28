package org.csu.mypetstore.admin.service;

import org.csu.mypetstore.admin.mapper.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class OrderService {
    private final OrderMapper orders;
    public static final Map<String, String> STATES;
    static {
        var states = new LinkedHashMap<String, String>();
        states.put("ALL", "全部状态");
        states.put("PENDING_PAYMENT", "待支付");
        states.put("PAID", "待发货");
        states.put("SHIPPED", "已发货");
        states.put("COMPLETED", "已完成");
        states.put("CANCELLED", "已取消");
        STATES = Collections.unmodifiableMap(states);
    }

    public OrderService(OrderMapper orders) {
        this.orders = orders;
    }

    public static class Invalid extends RuntimeException {
        public Invalid(String message) { super(message); }
    }

    public record Filter(String orderNo, String status, int page, int size) {
        public static Filter parse(Map<String, String> params) {
            String no = params.getOrDefault("orderNo", "").strip();
            if (no.codePointCount(0, no.length()) > 40) throw new Invalid("订单号最多 40 个字符");
            String status = params.getOrDefault("status", "ALL");
            if (!STATES.containsKey(status)) throw new Invalid("订单状态无效");
            try {
                int page = Math.max(1, Integer.parseInt(params.getOrDefault("page", "1")));
                int size = Integer.parseInt(params.getOrDefault("pageSize", "10"));
                if (size < 1 || size > 50) throw new Invalid("每页条数须在 1 至 50 之间");
                return new Filter(no, status, page, size);
            } catch (NumberFormatException ex) {
                throw new Invalid("页码和每页条数须为有效整数");
            }
        }
    }

    public record Page(List<OrderMapper.Summary> rows, long total, long pages) {}
    public record Detail(OrderMapper.Header order, List<OrderMapper.Line> lines, int quantity) {}

    public Page search(Filter filter) {
        long total = orders.count(filter.orderNo(), filter.status());
        long offset = (long) (filter.page() - 1) * filter.size();
        List<OrderMapper.Summary> rows = offset >= total ? List.of()
                : orders.page(filter.orderNo(), filter.status(), filter.size(), offset);
        return new Page(rows, total, (total + filter.size() - 1) / filter.size());
    }

    public enum Shipment { SHIPPED, ALREADY_HANDLED, NOT_PAID, NOT_FOUND }

    @Transactional
    public Shipment ship(long id) {
        if (orders.ship(id) == 1) return Shipment.SHIPPED;
        var current = orders.header(id);
        if (current == null) return Shipment.NOT_FOUND;
        return current.shippedAt() != null ? Shipment.ALREADY_HANDLED : Shipment.NOT_PAID;
    }

    public Detail detail(long id) {
        var order = orders.header(id);
        if (order == null) return null;
        var lines = orders.lines(id);
        return new Detail(order, lines, lines.stream().mapToInt(OrderMapper.Line::quantity).sum());
    }
}
