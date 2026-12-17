package com.remotejobplatform.jobservice;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    static final KeyPair JWT_KEY_PAIR;
    static final String JWT_KID = "test-1";

    static {
        POSTGRES.start();
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            JWT_KEY_PAIR = generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot generate test RSA key pair", ex);
        }
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.internal-token", () -> "test-internal-token");
        registry.add("app.jwt.public-key", AbstractIntegrationTest::publicKeyBase64);
        registry.add("app.jwt.jwks-url", () -> "http://localhost:1/jwks");
        // base64 của 32 byte cố định cho test mã hoá chat settings.
        registry.add("app.chat.settings-enc-key",
                () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
    }

    static String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(JWT_KEY_PAIR.getPublic().getEncoded());
    }

    static String accessToken(long userId, String role) {
        try {
            Instant now = Instant.now();
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(JWT_KID)
                    .type(JOSEObjectType.JWT)
                    .build();

            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("auth-service")
                    .audience("job-service")
                    .subject(String.valueOf(userId))
                    .claim("roles", List.of(role))
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(900)))
                    .jwtID(UUID.randomUUID().toString())
                    .build();

            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) JWT_KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot mint test token", ex);
        }
    }

    static String expiredToken(long userId, String role) {
        try {
            Instant past = Instant.now().minusSeconds(3600);
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(JWT_KID)
                    .type(JOSEObjectType.JWT)
                    .build();

            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("auth-service")
                    .audience("job-service")
                    .subject(String.valueOf(userId))
                    .claim("roles", List.of(role))
                    .issueTime(Date.from(past.minusSeconds(900)))
                    .expirationTime(Date.from(past))
                    .build();

            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) JWT_KEY_PAIR.getPrivate()));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot mint expired test token", ex);
        }
    }

    static String tokenSignedWithForeignKey(long userId, String role) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair foreign = generator.generateKeyPair();

            Instant now = Instant.now();
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(JWT_KID)
                    .type(JOSEObjectType.JWT)
                    .build();

            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("auth-service")
                    .audience("job-service")
                    .subject(String.valueOf(userId))
                    .claim("roles", List.of(role))
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(900)))
                    .build();

            SignedJWT jwt = new SignedJWT(header, claims);
            jwt.sign(new RSASSASigner((RSAPrivateKey) foreign.getPrivate()));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot mint foreign test token", ex);
        }
    }

    @SuppressWarnings("unused")
    private static RSAPublicKey unused() {
        return (RSAPublicKey) JWT_KEY_PAIR.getPublic();
    }
}
