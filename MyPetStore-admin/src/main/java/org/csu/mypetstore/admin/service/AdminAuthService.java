package org.csu.mypetstore.admin.service;

import org.csu.mypetstore.admin.mapper.AdminMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

@Service
public class AdminAuthService {
    private final AdminMapper admins;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    public AdminAuthService(AdminMapper admins) {
        this.admins = admins;
    }

    public Optional<Long> authenticate(String username, String password) {
        String name = username.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 50
                || password.isEmpty() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return Optional.empty();
        }
        var account = admins.credentials(name);
        boolean matches = encoder.matches(password, account == null ? dummyHash : account.passwordHash());
        return matches && account != null ? Optional.of(account.id()) : Optional.empty();
    }

    public String enabledName(long id) {
        return admins.enabledName(id);
    }
}
