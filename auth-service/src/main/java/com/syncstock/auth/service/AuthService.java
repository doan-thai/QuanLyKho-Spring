package com.syncstock.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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

    /** Giới hạn số entry tối đa trong cache chống DoS bộ nhớ. */
    static final long FAILED_LOGIN_MAX_ENTRIES = 10_000L;

    static Cache<String, Integer> buildFailedLoginCache(Ticker ticker) {
        return Caffeine.newBuilder()
                .ticker(ticker)
                .expireAfterWrite(Duration.ofMinutes(FAILED_LOGIN_RESET_MINUTES))
                .maximumSize(FAILED_LOGIN_MAX_ENTRIES)
                .build();
    }

    /** Lưu trạng thái đăng nhập thất bại theo username (bounded + TTL 15 phút). */
    private final Cache<String, Integer> failedLoginStore = buildFailedLoginCache(Ticker.systemTicker());

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public RegisterResponse register(RegisterRequest request) {
        String username = request.getUsername().trim();

        if (userRepository.existsByUsername(username)) {
            throw new AppException(HttpStatus.BAD_REQUEST, "Tên đăng nhập đã tồn tại.");
        }

        boolean hasAdmin = !userRepository.findByRoleForUpdate(SecurityConstants.ROLE_ADMIN).isEmpty();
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

        String passwordHash = passwordEncoder.encode(request.getPassword().trim());

        User user = User.builder()
                .username(username)
                .passwordHash(passwordHash)
                .role(role)
                .isActive(true)
                .build();

        user = userRepository.saveAndFlush(user);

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

        String token = jwtUtils.generateToken(user.getId(), user.getUsername(), user.getRole());

        ResponseCookie cookie = ResponseCookie.from(SecurityConstants.COOKIE_NAME, token)
                .httpOnly(true)
                .path("/")
                .maxAge(Duration.ofMinutes(60))
                .sameSite("Lax")
                .build();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        log.info("Đăng nhập thành công cho người dùng '{}' (Role: {}).", username, user.getRole());
        return ResponseEntity.ok(new LoginResponse(token, user.getUsername(), user.getRole(), 0));
    }

    public void logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        ResponseCookie cookie = ResponseCookie.from(SecurityConstants.COOKIE_NAME, "")
                .httpOnly(true)
                .path("/")
                .maxAge(0)
                .sameSite("Lax")
                .build();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    // ─────────────────────────── Internal helpers ───────────────────────────

    /**
     * Tăng bộ đếm đăng nhập thất bại cho username.
     * Nếu cửa sổ 15 phút đã hết thì cache tự động expire và khởi tạo lại từ 1.
     *
     * @return số lần thất bại hiện tại (sau khi tăng)
     */
    int incrementFailedLoginCount(String username) {
        return failedLoginStore.asMap().merge(username, 1, Integer::sum);
    }

    /**
     * Reset bộ đếm về 0 (xóa khỏi cache) khi đăng nhập thành công.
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
