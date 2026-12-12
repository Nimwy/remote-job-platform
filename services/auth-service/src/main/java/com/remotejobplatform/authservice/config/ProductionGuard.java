package com.remotejobplatform.authservice.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Chặn cấu hình nguy hiểm ở production ngay khi khởi động:
 * cookie auth phải secure, secret phải đủ mạnh, internal token phải có.
 */
@Component
public class ProductionGuard implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ProductionGuard.class);

    private final boolean production;
    private final boolean authCookieSecure;
    private final String internalToken;
    private final String adminPassword;

    public ProductionGuard(@Value("${app.env:development}") String env,
                           @Value("${app.auth-cookie-secure:false}") boolean authCookieSecure,
                           @Value("${app.internal-token:}") String internalToken,
                           @Value("${app.admin.password:}") String adminPassword) {
        this.production = "production".equalsIgnoreCase(env);
        this.authCookieSecure = authCookieSecure;
        this.internalToken = internalToken;
        this.adminPassword = adminPassword;
    }

    @Override
    public void afterPropertiesSet() {
        if (!production) {
            return;
        }

        if (!authCookieSecure) {
            throw new IllegalStateException(
                    "PRODUCTION: AUTH_COOKIE_SECURE phải là true khi chạy qua HTTPS");
        }
        if (internalToken == null || internalToken.length() < 32) {
            throw new IllegalStateException(
                    "PRODUCTION: INTERNAL_TOKEN phải có ít nhất 32 ký tự");
        }
        if (adminPassword != null && !adminPassword.isBlank() && adminPassword.length() < 12) {
            throw new IllegalStateException(
                    "PRODUCTION: ADMIN_PASSWORD phải có ít nhất 12 ký tự nếu được set");
        }

        log.info("Production config guard passed");
    }
}
