package com.remotejobplatform.authservice.config;

import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS tường minh cho API.
 *
 * - Chỉ allowlist origin cấu hình (`ALLOWED_ORIGINS`), không bao giờ dùng `*`.
 * - `allowCredentials=true` vì auth dùng cookie.
 * - Chỉ mở method/header thực dùng.
 *
 * Khi frontend và API cùng origin (qua Next rewrite hoặc Nginx) thì CORS không cần,
 * nhưng cấu hình này bảo vệ trường hợp gọi cross-origin (dev FE :3000 → :8000, domain khác).
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final String[] allowedOrigins;

    public CorsConfig(@Value("${app.security.allowed-origins:}") String allowedOrigins) {
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toArray(String[]::new);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOrigins.length == 0) {
            return;
        }

        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("Content-Type", "X-Request-Id")
                .exposedHeaders("X-Request-Id")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
