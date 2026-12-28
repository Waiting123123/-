package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.entity.User;
import org.csu.mypetstore.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class ProfileService {
    private final UserMapper users;

    public ProfileService(UserMapper users) {
        this.users = users;
    }

    public static class Forbidden extends RuntimeException {}

    public record Profile(String displayName, String email, String phone) {
        private static final Pattern EMAIL = Pattern.compile(
                "[A-Za-z0-9_%+\\-]+(?:\\.[A-Za-z0-9_%+\\-]+)*@[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*(?:\\.[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*)+");

        public Profile {
            displayName = displayName == null ? "" : displayName.strip();
            email = optional(email);
            phone = optional(phone);
        }

        private static String optional(String value) {
            return value == null || value.isBlank() ? null : value.strip();
        }

        public Map<String, String> errors() {
            var errors = new LinkedHashMap<String, String>();
            if (displayName.isBlank() || displayName.codePointCount(0, displayName.length()) > 50
                    || displayName.codePoints().anyMatch(Character::isISOControl)) {
                errors.put("displayName", "请输入 1 至 50 个字符的显示名称，不能包含控制字符。");
            }
            if (email != null && (email.length() > 100 || !EMAIL.matcher(email).matches())) {
                errors.put("email", "请输入有效的邮箱地址，最多 100 个字符。");
            }
            if (phone != null && (phone.length() > 30 || !phone.matches("[+]?[0-9][0-9 -]*[0-9]")
                    || !phone.replaceAll("[^0-9]", "").matches("[0-9]{7,15}"))) {
                errors.put("phone", "请输入 7 至 15 位数字，可带国际区号、空格或短横线，总长不超过 30 个字符。");
            }
            return errors;
        }
    }

    public Profile read(long id, LocalDateTime version) {
        User user = users.selectOne(Wrappers.<User>lambdaQuery()
                .select(User::getDisplayName, User::getEmail, User::getPhone)
                .eq(User::getId, id).eq(User::getRole, "CUSTOMER")
                .eq(User::getStatus, "ENABLED").eq(User::getUpdatedAt, version));
        if (user == null) throw new Forbidden();
        return new Profile(user.getDisplayName(), user.getEmail(), user.getPhone());
    }

    @Transactional
    public LocalDateTime save(long id, LocalDateTime version, Profile profile) {
        if (!profile.errors().isEmpty()) throw new IllegalArgumentException("个人资料校验失败");
        if (profile.equals(read(id, version))) return version;

        // 和后台启停使用同一个版本条件，避免过期会话在提交时取得新的登录标记。
        int changed = users.update(null, Wrappers.<User>lambdaUpdate()
                .eq(User::getId, id).eq(User::getRole, "CUSTOMER")
                .eq(User::getStatus, "ENABLED").eq(User::getUpdatedAt, version)
                .set(User::getDisplayName, profile.displayName())
                .set(User::getEmail, profile.email()).set(User::getPhone, profile.phone())
                .setSql("updated_at = GREATEST(CURRENT_TIMESTAMP, updated_at + INTERVAL 1 SECOND)"));
        if (changed != 1) throw new Forbidden();
        return users.selectOne(Wrappers.<User>lambdaQuery()
                .select(User::getUpdatedAt).eq(User::getId, id)).getUpdatedAt();
    }
}
