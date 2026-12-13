package com.remotejobplatform.jobservice.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.remotejobplatform.jobservice.exception.ApiException;

/**
 * Xác thực token nội bộ cho các endpoint /internal/**.
 * So sánh constant-time và luôn từ chối khi token cấu hình rỗng.
 */
@Component
public class InternalTokenVerifier {

    private final String internalToken;

    public InternalTokenVerifier(@Value("${app.internal-token:}") String internalToken) {
        this.internalToken = internalToken;
    }

    public void requireAuthorized(String token) {
        if (!isAuthorized(token)) {
            throw new ApiException(401, "internal.unauthorized", "Unauthorized");
        }
    }

    private boolean isAuthorized(String token) {
        if (internalToken == null || internalToken.isBlank() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(
                internalToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
