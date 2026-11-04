package com.syncstock.auth.service;

import com.syncstock.auth.repository.UserRepository;
import com.syncstock.common.security.SessionTokenValidator;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthSessionTokenValidator implements SessionTokenValidator {
    private final UserRepository users;
    private final JdbcTemplate jdbc;

    @Override
    @Transactional(readOnly = true)
    public boolean isActive(String token, Claims claims) {
        Integer id = claims.get("userId", Integer.class);
        Long version = claims.get("tokenVersion", Long.class);
        if (id == null || version == null || claims.getId() == null || claims.getExpiration() == null) {
            return false;
        }
        // A fresh transaction/read on every lookup; only auth accesses its database.
        return users.findById(id).filter(user -> Boolean.TRUE.equals(user.getIsActive())
                        && version.equals(user.getTokenVersion())
                        && user.getUsername().equals(claims.get("username", String.class))
                        && user.getRole().equals(claims.get("role", String.class)))
                .isPresent()
                && Boolean.FALSE.equals(jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM revoked_tokens WHERE jti = ?)",
                        Boolean.class, claims.getId()));
    }
}
