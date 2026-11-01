package com.syncstock.common.config;

import com.syncstock.common.exception.GlobalExceptionHandler;
import com.syncstock.common.security.JwtAuthenticationFilter;
import com.syncstock.common.security.JwtUtils;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.annotation.Value;
import com.syncstock.common.security.SessionTokenValidator;
import com.syncstock.common.security.CachedSessionTokenValidator;
import com.syncstock.common.security.RemoteSessionStatusClient;

/**
 * Auto-Configuration cho common-lib.
 * Sử dụng @Import thay vì khởi tạo @Bean thủ công để đảm bảo Spring
 * tự quản lý vòng đời Bean và tiêm @Value từ application.yml (jwt.secret,
 * jwt.expiration-ms, ...) vào JwtUtils đúng cách — tránh bị override bởi
 * các hằng số DEFAULT_* cứng trong code.
 */
@AutoConfiguration
@Import({JwtUtils.class, JwtAuthenticationFilter.class, GlobalExceptionHandler.class})
public class CommonAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(SessionTokenValidator.class)
    public SessionTokenValidator sessionTokenValidator(JwtUtils jwt,
            @Value("${services.auth.url:${AUTH_SERVICE_URL:http://localhost:5001}}") String authUrl) {
        return new CachedSessionTokenValidator(new RemoteSessionStatusClient(authUrl, jwt)::isActive);
    }
}
