package com.remotejobplatform.authservice.security;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.jwk.RSAKey;

/**
 * Nguồn khoá ký JWT.
 *
 * - Có `app.jwt.private-key` (base64 PKCS#8) → dùng khoá cố định, public key suy ra từ private key.
 * - Không có → chỉ được phép ở dev; sinh key pair tạm và log cảnh báo.
 * - Production mà thiếu key → dừng khởi động.
 *
 * Khoá cố định là yêu cầu bắt buộc khi chạy nhiều instance/restart,
 * vì key sinh lại sẽ làm mọi access token cũ invalid.
 */
@Component
public class JwtKeyProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyProvider.class);

    private final RSAKey rsaKey;

    public JwtKeyProvider(@Value("${app.jwt.private-key:}") String privateKeyBase64,
                          @Value("${app.jwt.key-id:dev-1}") String keyId,
                          @Value("${app.env:development}") String env) {
        boolean production = "production".equalsIgnoreCase(env);

        if (privateKeyBase64 == null || privateKeyBase64.isBlank()) {
            if (production) {
                throw new IllegalStateException(
                        "PRODUCTION: cần JWT_PRIVATE_KEY (base64 PKCS#8) để token không bị invalid sau restart");
            }
            this.rsaKey = generateDevelopmentKey(keyId);
            log.warn("JWT key pair generated at startup (dev only). Set JWT_PRIVATE_KEY for stable keys.");
            return;
        }

        try {
            this.rsaKey = parsePrivateKey(privateKeyBase64, keyId);
            log.info("JWT signing key loaded from configuration (kid={})", keyId);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("JWT_PRIVATE_KEY không hợp lệ (cần base64 PKCS#8)", ex);
        }
    }

    public RSAKey key() {
        return rsaKey;
    }

    public String keyId() {
        return rsaKey.getKeyID();
    }

    /** JWKS công khai (không chứa private key). */
    public Map<String, Object> jwks() {
        return Map.of("keys", java.util.List.of(rsaKey.toPublicJWK().toJSONObject()));
    }

    private RSAKey generateDevelopmentKey(String keyId) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            return new RSAKey.Builder((java.security.interfaces.RSAPublicKey) keyPair.getPublic())
                    .privateKey(keyPair.getPrivate())
                    .keyID(keyId)
                    .build();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không sinh được RSA key pair", ex);
        }
    }

    private RSAKey parsePrivateKey(String base64, String keyId) throws GeneralSecurityException {
        byte[] der = Base64.getDecoder().decode(base64.replaceAll("\\s", ""));
        PrivateKey privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(der));

        if (!(privateKey instanceof RSAPrivateCrtKey crtKey)) {
            throw new IllegalArgumentException("Private key phải là RSA CRT (PKCS#8)");
        }

        java.security.PublicKey publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crtKey.getModulus(), crtKey.getPublicExponent()));

        return new RSAKey.Builder((java.security.interfaces.RSAPublicKey) publicKey)
                .privateKey(privateKey)
                .keyID(keyId)
                .build();
    }
}
