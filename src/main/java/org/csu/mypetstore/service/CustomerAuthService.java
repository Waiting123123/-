package org.csu.mypetstore.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.csu.mypetstore.entity.User;
import org.csu.mypetstore.mapper.UserMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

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

    private boolean enabledCustomer(User user) {
        return user != null && "CUSTOMER".equals(user.getRole()) && "ENABLED".equals(user.getStatus());
    }
}
