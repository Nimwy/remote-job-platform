package com.remotejobplatform.authservice;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractAuthIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    static {
        POSTGRES.start();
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
    }
}
