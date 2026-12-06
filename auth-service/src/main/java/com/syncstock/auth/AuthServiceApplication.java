package com.syncstock.auth;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

/**
 * Auth Service - Entry Point.
 * Không cần khai báo scanBasePackages = "com.syncstock.common" vì
 * common-lib đã đăng ký AutoConfiguration qua META-INF/spring/
 * org.springframework.boot.autoconfigure.AutoConfiguration.imports —
 * Spring Boot tự động nạp mà không cần component scan thêm.
 */
@SpringBootApplication
public class AuthServiceApplication {

    @PostConstruct
    public void initTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
    }

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
