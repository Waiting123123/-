package org.csu.mypetstore.admin.service;

import org.csu.mypetstore.admin.mapper.CustomerMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CustomerService {
    private static final Set<String> STATUSES = Set.of("ENABLED", "DISABLED");
    private final CustomerMapper customers;

    public CustomerService(CustomerMapper customers) {
        this.customers = customers;
    }

    public static class Invalid extends RuntimeException {
        public Invalid(String message) { super(message); }
    }

    public record Filter(String username, String status, int page, int size) {
        public static Filter parse(Map<String, String> params) {
            String username = params.getOrDefault("username", "").strip();
            if (username.codePointCount(0, username.length()) > 50) throw new Invalid("用户名最多 50 个字符");
            String status = params.getOrDefault("status", "ALL");
            if (!"ALL".equals(status) && !STATUSES.contains(status)) throw new Invalid("账号状态无效");
            try {
                int page = Math.max(1, Integer.parseInt(params.getOrDefault("page", "1")));
                int size = Integer.parseInt(params.getOrDefault("pageSize", "10"));
                if (size < 1 || size > 50) throw new Invalid("每页条数须为 1 至 50 之间的整数");
                return new Filter(username, status, page, size);
            } catch (NumberFormatException ex) {
                throw new Invalid("页码和每页条数须为有效整数");
            }
        }
    }

    public record Page(List<CustomerMapper.Customer> rows, long total, long pages) {}

    @Transactional(readOnly = true)
    public Page search(Filter filter) {
        long count = customers.count(filter.username(), filter.status());
        long offset = (long) (filter.page() - 1) * filter.size();
        return new Page(offset >= count ? List.of()
                : customers.page(filter.username(), filter.status(), filter.size(), offset),
                count, (count + filter.size() - 1) / filter.size());
    }

    public enum Result { UPDATED, UNCHANGED, UNAVAILABLE }

    @Transactional
    public Result changeStatus(long id, String target) {
        if (id <= 0) throw new Invalid("用户编号须为正整数");
        if (target == null || !STATUSES.contains(target)) throw new Invalid("请选择启用或禁用");
        String current = customers.lockStatus(id);
        if (current == null) return Result.UNAVAILABLE;
        if (target.equals(current)) return Result.UNCHANGED;
        if (customers.changeStatus(id, target) != 1) throw new IllegalStateException("账号状态更新失败");
        return Result.UPDATED;
    }
}
