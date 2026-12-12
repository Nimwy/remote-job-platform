package com.remotejobplatform.authservice;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.sun.net.httpserver.HttpServer;

@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractAuthIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    private static final HttpServer GOOGLE_STUB;
    private static final String GOOGLE_STUB_URL;

    static {
        POSTGRES.start();
        try {
            GOOGLE_STUB = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            GOOGLE_STUB.createContext("/token", exchange -> {
                byte[] body = """
                        {"access_token":"test-google-token","token_type":"Bearer","expires_in":3600}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            GOOGLE_STUB.createContext("/userinfo", exchange -> {
                String authorization = exchange.getRequestHeaders().getFirst("Authorization");
                if (!"Bearer test-google-token".equals(authorization)) {
                    exchange.sendResponseHeaders(401, -1);
                    exchange.close();
                    return;
                }
                byte[] body = """
                        {"sub":"google-sub-1","email":"google.hr@example.com","name":"Google HR"}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            GOOGLE_STUB.start();
            GOOGLE_STUB_URL = "http://localhost:" + GOOGLE_STUB.getAddress().getPort();
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot start Google OAuth stub", ex);
        }
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.internal-token", () -> "");
        registry.add("app.job-service.base-url", () -> "http://localhost:1");
        registry.add("app.projection.retry-interval-ms", () -> "3600000");
        registry.add("app.rate-limit.login.limit", () -> "10000");
        registry.add("app.rate-limit.register.limit", () -> "10000");
        registry.add("app.rate-limit.refresh.limit", () -> "10000");
        registry.add("app.rate-limit.password.limit", () -> "10000");

        registry.add("app.oauth.google.client-id", () -> "test-client-id");
        registry.add("app.oauth.google.client-secret", () -> "test-client-secret");
        registry.add("app.oauth.google.redirect-uri",
                () -> "http://localhost:8081/api/auth/google/callback");
        registry.add("app.oauth.google.frontend-url", () -> "http://localhost:3000");
        registry.add("app.oauth.google.auth-uri", () -> GOOGLE_STUB_URL + "/authorize");
        registry.add("app.oauth.google.token-uri", () -> GOOGLE_STUB_URL + "/token");
        registry.add("app.oauth.google.userinfo-uri", () -> GOOGLE_STUB_URL + "/userinfo");
    }
}
