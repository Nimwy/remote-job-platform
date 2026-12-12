package com.remotejobplatform.jobservice.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Chặn cấu hình nguy hiểm ở production ngay khi khởi động,
 * thay vì chạy âm thầm với cookie không secure hoặc internal token rỗng.
 */
@Component
public class ProductionGuard implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ProductionGuard.class);

    private final boolean production;
    private final boolean visitorCookieSecure;
    private final String internalToken;
    private final String jwtPublicKey;
    private final String jwksUrl;

    public ProductionGuard(@Value("${app.env:development}") String env,
                           @Value("${app.visitor-cookie-secure:false}") boolean visitorCookieSecure,
                           @Value("${app.internal-token:}") String internalToken,
                           @Value("${app.jwt.public-key:}") String jwtPublicKey,
                           @Value("${app.jwt.jwks-url:}") String jwksUrl) {
        this.production = "production".equalsIgnoreCase(env);
        this.visitorCookieSecure = visitorCookieSecure;
        this.internalToken = internalToken;
        this.jwtPublicKey = jwtPublicKey;
        this.jwksUrl = jwksUrl;
    }

    @Override
    public void afterPropertiesSet() {
        if (!production) {
            return;
        }

        if (!visitorCookieSecure) {
            throw new IllegalStateException(
                    "PRODUCTION: VISITOR_COOKIE_SECURE phải là true khi chạy qua HTTPS");
        }
        if (internalToken == null || internalToken.length() < 32) {
            throw new IllegalStateException(
                    "PRODUCTION: INTERNAL_TOKEN phải có ít nhất 32 ký tự");
        }
        if ((jwtPublicKey == null || jwtPublicKey.isBlank())
                && (jwksUrl == null || jwksUrl.isBlank())) {
            throw new IllegalStateException(
                    "PRODUCTION: cần JWT_PUBLIC_KEY hoặc AUTH_SERVICE_JWKS_URL để verify token");
        }

        log.info("Production config guard passed");
    }
}
