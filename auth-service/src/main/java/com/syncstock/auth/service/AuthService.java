package com.syncstock.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.syncstock.auth.dto.*;
import com.syncstock.auth.entity.User;
import com.syncstock.auth.repository.UserRepository;
import com.syncstock.common.exception.AppException;
import com.syncstock.common.security.JwtUtils;
import com.syncstock.common.security.SecurityConstants;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    /** Thời gian tự động reset bộ đếm thất bại (15 phút). */
    static final long FAILED_LOGIN_RESET_MINUTES = 15;

    /** Shared bootstrap lock, retained by the database until transaction completion. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Bounded cache lưu trạng thái đăng nhập thất bại theo username.
     * Tự động dọn dẹp sau 15 phút (expireAfterWrite) và giới hạn tối đa 10,000 mục ngăn DoS/Memory Leak.
     */
    private final Cache<String, Integer> failedLoginStore = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(FAILED_LOGIN_RESET_MINUTES))
            .maximumSize(10_000)
            .build();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;

    @Value("${app.cookie.secure:false}")
    private boolean cookieSecure;

    void setCookieSecure(boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        // Database lock is retained through commit/rollback, across service instances.
        jdbcTemplate.queryForObject("SELECT id FROM admin_bootstrap_lock WHERE id = 1 FOR UPDATE", Integer.class);
        String username = request.getUsername().trim();

        if (userRepository.existsByUsername(username)) {
            throw new AppException(HttpStatus.BAD_REQUEST, "Tên đăng nhập đã tồn tại.");
        }

        boolean hasAdmin = userRepository.existsByRole(SecurityConstants.ROLE_ADMIN);
        String role;

        if (!hasAdmin) {
            role = SecurityConstants.ROLE_ADMIN;
            log.info("Chưa có Admin nào trong hệ thống. Đăng ký tài khoản '{}' với quyền Admin.", username);
        } else {
            if (request.getRole() != null && !request.getRole().isBlank()
                    && !SecurityConstants.ROLE_THUKHO.equalsIgnoreCase(request.getRole().trim())) {
                throw new AppException(HttpStatus.BAD_REQUEST,
                        "Hệ thống đã có Admin, chỉ cho phép tự đăng ký tài khoản với vai trò ThuKho.");
            }
            role = SecurityConstants.ROLE_THUKHO;
        }

        String passwordHash = passwordEncoder.encode(request.getPassword());

        User user = User.builder()
                .username(username)
                .passwordHash(passwordHash)
                .role(role)
                .isActive(true)
                .build();

        user = userRepository.save(user);

        UserResponse userResponse = new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.getIsActive()
        );

        return new RegisterResponse("Đăng ký thành công", userResponse);
    }

    public ResponseEntity<?> login(LoginRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        String username = request.getUsername().trim();
        Optional<User> userOpt = userRepository.findByUsername(username);

        if (userOpt.isEmpty()) {
            int failed = incrementFailedLoginCount(username);
            log.warn("Đăng nhập thất bại: người dùng '{}' không tồn tại. Lần thất bại: {}", username, failed);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new LoginErrorResponse("Sai username hoặc password", failed));
        }

        User user = userOpt.get();

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            log.warn("Đăng nhập thất bại: tài khoản '{}' đã bị khóa.", username);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Tài khoản đã bị khóa."));
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            int failed = incrementFailedLoginCount(username);
            log.warn("Đăng nhập thất bại: sai mật khẩu cho '{}'. Lần thất bại: {}", username, failed);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new LoginErrorResponse("Sai username hoặc password", failed));
        }

        // Đăng nhập thành công → xóa bộ đếm thất bại
        resetFailedLoginCount(username);

        String token = jwtUtils.generateToken(user.getId(), user.getUsername(), user.getRole(), user.getTokenVersion());

        ResponseCookie cookie = ResponseCookie.from(SecurityConstants.COOKIE_NAME, token)
                .httpOnly(true)
                .path("/")
                .maxAge(Duration.ofMillis(jwtUtils.getExpirationMs()))
                .sameSite("Lax")
                .secure(cookieSecure)
                .build();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        log.info("Đăng nhập thành công cho người dùng '{}' (Role: {}).", username, user.getRole());
        return ResponseEntity.ok(new LoginResponse(token, user.getUsername(), user.getRole(), 0));
    }

    @Transactional
    public void logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        revokeIfValid(jwtUtils.extractToken(httpRequest));
        // Clear/revoke the browser cookie as well when it differs from the Bearer token.
        if (httpRequest.getCookies() != null) {
            for (jakarta.servlet.http.Cookie cookie : httpRequest.getCookies()) {
                if (SecurityConstants.COOKIE_NAME.equals(cookie.getName())) {
                    revokeIfValid(cookie.getValue());
                }
            }
        }
        jdbcTemplate.update("DELETE FROM revoked_tokens WHERE expires_at_ms < ?", System.currentTimeMillis());
        ResponseCookie cookie = ResponseCookie.from(SecurityConstants.COOKIE_NAME, "")
                .httpOnly(true)
                .path("/")
                .maxAge(0)
                .sameSite("Lax")
                .secure(cookieSecure)
                .build();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void revokeIfValid(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        io.jsonwebtoken.Claims claims;
        try {
            claims = jwtUtils.getClaims(token);
        } catch (io.jsonwebtoken.JwtException | IllegalArgumentException ex) {
            return; // Invalid/expired credentials do not prevent browser logout.
        }
        if (claims.getId() != null && claims.getExpiration() != null) {
            jdbcTemplate.update("INSERT INTO revoked_tokens (jti, expires_at_ms) VALUES (?, ?) "
                            + "ON DUPLICATE KEY UPDATE expires_at_ms = expires_at_ms",
                    claims.getId(), claims.getExpiration().getTime());
        }
    }

    // ─────────────────────────── Internal helpers ───────────────────────────

    /**
     * Tăng bộ đếm đăng nhập thất bại cho username.
     * Sử dụng Caffeine Cache bounded tự dọn dẹp sau 15 phút.
     *
     * @return số lần thất bại hiện tại (sau khi tăng)
     */
    int incrementFailedLoginCount(String username) {
        Integer count = failedLoginStore.asMap().compute(username, (key, existing) -> (existing == null ? 1 : existing + 1));
        return count != null ? count : 1;
    }

    /**
     * Reset bộ đếm về 0 khi đăng nhập thành công.
     */
    void resetFailedLoginCount(String username) {
        failedLoginStore.invalidate(username);
    }

    /**
     * Lấy số lần thất bại hiện tại (để test). Trả về 0 nếu chưa có hoặc đã hết hạn.
     */
    int getFailedLoginCount(String username) {
        Integer count = failedLoginStore.getIfPresent(username);
        return count != null ? count : 0;
    }
}
