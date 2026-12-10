package com.remotejobplatform.authservice.security;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;

@Component
public class JwtService {

    private static final String ISSUER = "auth-service";
    private static final String AUDIENCE = "job-service";
    private static final String KEY_ID = "dev-1";
    private static final Duration ACCESS_TTL = Duration.ofMinutes(15);

    private final KeyPair keyPair;

    public JwtService() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            this.keyPair = generator.generateKeyPair();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Cannot generate RSA key pair", ex);
        }
    }

    public String issueAccessToken(User user) {
        try {
            Instant now = Instant.now();
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(KEY_ID)
                    .type(JOSEObjectType.JWT)
                    .build();

            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(ISSUER)
                    .audience(AUDIENCE)
                    .subject(String.valueOf(user.getId()))
                    .claim("roles", List.of(user.getRole().name()))
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(ACCESS_TTL)))
                    .jwtID(UUID.randomUUID().toString())
                    .build();

            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner(keyPair.getPrivate()));
            return jwt.serialize();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Cannot issue access token", ex);
        }
    }

    /**
     * JWKS công khai để service khác verify access token.
     * Dev dùng key pair sinh lúc khởi động; production thay bằng key cố định.
     */
    public Map<String, Object> jwks() {
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();

        return Map.of("keys", List.of(Map.of(
                "kty", "RSA",
                "kid", KEY_ID,
                "use", "sig",
                "alg", "RS256",
                "n", Base64URL.encode(publicKey.getModulus()).toString(),
                "e", Base64URL.encode(publicKey.getPublicExponent()).toString()
        )));
    }

    public JWTClaimsSet parseAccessToken(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);

            if (!KEY_ID.equals(jwt.getHeader().getKeyID())) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }
            if (!jwt.verify(new RSASSAVerifier((RSAPublicKey) keyPair.getPublic()))) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }

            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!ISSUER.equals(claims.getIssuer())) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }
            if (claims.getAudience() == null || !claims.getAudience().contains(AUDIENCE)) {
                throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
            }

            Date expiration = claims.getExpirationTime();
            if (expiration == null || expiration.toInstant().isBefore(Instant.now())) {
                throw new ApiException(401, "auth.token_expired", "Token đã hết hạn");
            }

            return claims;
        } catch (ParseException | JOSEException ex) {
            throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
        }
    }
}
