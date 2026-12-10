package com.remotejobplatform.jobservice.security;

import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.remotejobplatform.jobservice.exception.ApiException;

/**
 * Verify access token do auth-service phát hành.
 *
 * Hai nguồn khoá:
 * 1. `app.jwt.public-key` (PEM/base64) — dùng cho test hoặc triển khai đơn giản.
 * 2. JWKS từ `app.jwt.jwks-url` — mặc định, có cache ngắn để tránh gọi mỗi request.
 */
@Component
public class JwtVerifier {

    private static final Logger log = LoggerFactory.getLogger(JwtVerifier.class);
    private static final String EXPECTED_ALG = "RS256";

    private final String issuer;
    private final String audience;
    private final String staticPublicKey;
    private final String jwksUrl;
    private final Duration jwksCacheTtl;
    private final RestClient restClient;

    private volatile JWKSet cachedJwks;
    private volatile Instant cachedAt;

    public JwtVerifier(@Value("${app.jwt.issuer:auth-service}") String issuer,
                       @Value("${app.jwt.audience:job-service}") String audience,
                       @Value("${app.jwt.public-key:}") String staticPublicKey,
                       @Value("${app.jwt.jwks-url:http://localhost:8081/api/auth/jwks}") String jwksUrl,
                       @Value("${app.jwt.jwks-cache-seconds:300}") long cacheSeconds,
                       @Value("${app.jwt.timeout-ms:2000}") int timeoutMs) {
        this.issuer = issuer;
        this.audience = audience;
        this.staticPublicKey = staticPublicKey;
        this.jwksUrl = jwksUrl;
        this.jwksCacheTtl = Duration.ofSeconds(cacheSeconds);

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));

        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public AuthenticatedUser verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);

            if (!JWSAlgorithm.RS256.getName().equals(jwt.getHeader().getAlgorithm().getName())) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }

            JWK key = resolveKey(jwt.getHeader().getKeyID());
            if (!jwt.verify(new RSASSAVerifier(key.toRSAKey()))) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }

            JWTClaimsSet claims = jwt.getJWTClaimsSet();

            if (!issuer.equals(claims.getIssuer())) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }
            if (claims.getAudience() == null || !claims.getAudience().contains(audience)) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }

            Instant expiration = claims.getExpirationTime() == null
                    ? null
                    : claims.getExpirationTime().toInstant();
            if (expiration == null || expiration.isBefore(Instant.now())) {
                throw new ApiException(401, "auth.token_expired", "Token đã hết hạn");
            }

            Long userId;
            try {
                userId = Long.parseLong(claims.getSubject());
            } catch (RuntimeException ex) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }

            List<String> roles = claims.getStringListClaim("roles");
            return new AuthenticatedUser(userId, roles == null ? List.of() : roles);
        } catch (ParseException | JOSEException ex) {
            throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
        }
    }

    private JWK resolveKey(String keyId) {
        if (!staticPublicKey.isBlank()) {
            return parseStaticKey(keyId);
        }

        JWKSet jwks = loadJwks();
        JWK key = keyId == null ? jwks.getKeys().getFirst() : jwks.getKeyByKeyId(keyId);
        if (key == null) {
            throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
        }
        return key;
    }

    private JWK parseStaticKey(String keyId) {
        try {
            String pem = staticPublicKey
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s", "");

            byte[] der = java.util.Base64.getDecoder().decode(pem);
            java.security.PublicKey publicKey = java.security.KeyFactory.getInstance("RSA")
                    .generatePublic(new java.security.spec.X509EncodedKeySpec(der));

            RSAKey.Builder builder = new RSAKey.Builder((java.security.interfaces.RSAPublicKey) publicKey);
            if (keyId != null) {
                builder.keyID(keyId);
            }
            return builder.build();
        } catch (RuntimeException | java.security.GeneralSecurityException ex) {
            throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
        }
    }

    private JWKSet loadJwks() {
        Instant now = Instant.now();
        JWKSet current = cachedJwks;
        if (current != null && cachedAt != null && cachedAt.plus(jwksCacheTtl).isAfter(now)) {
            return current;
        }

        try {
            String body = restClient.get()
                    .uri(jwksUrl)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);

            JWKSet fetched = JWKSet.parse(body);
            cachedJwks = fetched;
            cachedAt = now;
            return fetched;
        } catch (RuntimeException | ParseException ex) {
            log.warn("Cannot load JWKS from {}: {}", jwksUrl, ex.getMessage());
            if (current != null) {
                return current;
            }
            throw new ApiException(401, "auth.invalid_token", "Không xác thực được token");
        }
    }
}
