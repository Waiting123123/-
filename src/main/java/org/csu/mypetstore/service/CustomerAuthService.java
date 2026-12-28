package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.entity.User;
import org.csu.mypetstore.mapper.UserMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class CustomerAuthService {
    private final UserMapper users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    public CustomerAuthService(UserMapper users) {
        this.users = users;
    }

    public record Login(long id, LocalDateTime updatedAt) {}

    public Optional<Login> authenticate(String username, String password) {
        String name = username.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 50
                || password.isEmpty() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return Optional.empty();
        }
        User user = users.selectOne(Wrappers.<User>lambdaQuery()
                .select(User::getId, User::getPasswordHash, User::getRole, User::getStatus, User::getUpdatedAt)
                .eq(User::getUsername, name));
        boolean matches = encoder.matches(password, user == null ? dummyHash : user.getPasswordHash());
        return matches && enabledCustomer(user)
                ? Optional.of(new Login(user.getId(), user.getUpdatedAt())) : Optional.empty();
    }

    public Optional<String> displayName(long id, LocalDateTime loginVersion) {
        User user = users.selectOne(Wrappers.<User>lambdaQuery()
                .select(User::getDisplayName, User::getRole, User::getStatus)
                .eq(User::getId, id).eq(User::getUpdatedAt, loginVersion));
        return enabledCustomer(user) ? Optional.of(user.getDisplayName()) : Optional.empty();
    }

    public enum PasswordResult {
        CHANGED, FORBIDDEN, WRONG_CURRENT, SAME_PASSWORD, INVALID_LENGTH, TOO_MANY_BYTES,
        WHITESPACE, WEAK, MISMATCH
    }

    private static final Pattern SYMBOL = Pattern.compile("[\\p{P}\\p{S}]");

    @Transactional
    public PasswordResult changePassword(long id, LocalDateTime version, String current,
                                         String next, String confirmation) {
        // 串行校验同一账号的改密请求，等待方必须使用最新密码。
        User user = users.selectOne(Wrappers.<User>lambdaQuery()
                .select(User::getPasswordHash)
                .eq(User::getId, id).eq(User::getRole, "CUSTOMER")
                .eq(User::getStatus, "ENABLED").eq(User::getUpdatedAt, version).last("FOR UPDATE"));
        if (user == null) return PasswordResult.FORBIDDEN;
        if (current.isEmpty() || current.getBytes(StandardCharsets.UTF_8).length > 72
                || !encoder.matches(current, user.getPasswordHash())) return PasswordResult.WRONG_CURRENT;
        if (!next.equals(confirmation)) return PasswordResult.MISMATCH;
        if (next.equals(current)) return PasswordResult.SAME_PASSWORD;
        int length = next.codePointCount(0, next.length());
        if (length < 8 || length > 32) return PasswordResult.INVALID_LENGTH;
        if (next.getBytes(StandardCharsets.UTF_8).length > 72) return PasswordResult.TOO_MANY_BYTES;
        if (next.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)
                || Character.isISOControl(c))) return PasswordResult.WHITESPACE;
        int kinds = (next.codePoints().anyMatch(Character::isLetter) ? 1 : 0)
                + (next.codePoints().anyMatch(Character::isDigit) ? 1 : 0)
                + (SYMBOL.matcher(next).find() ? 1 : 0);
        if (kinds < 2) return PasswordResult.WEAK;

        // updated_at 同时是跨端会话标记。显式保持原值，避免 MySQL 自动更新使其他浏览器退出。
        int changed = users.update(null, Wrappers.<User>lambdaUpdate()
                .eq(User::getId, id).eq(User::getRole, "CUSTOMER")
                .eq(User::getStatus, "ENABLED").eq(User::getUpdatedAt, version)
                .set(User::getPasswordHash, encoder.encode(next)).setSql("updated_at = updated_at"));
        if (changed != 1) throw new IllegalStateException("密码更新失败");
        return PasswordResult.CHANGED;
    }

    private boolean enabledCustomer(User user) {
        return user != null && "CUSTOMER".equals(user.getRole()) && "ENABLED".equals(user.getStatus());
    }
}
