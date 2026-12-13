package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import io.micrometer.core.instrument.MeterRegistry;

import jakarta.servlet.http.Cookie;

class AuthLoginIntegrationTest extends AbstractAuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void loginSetsAccessCookieAndMeReturnsUser() throws Exception {
        register("hr@example.com");

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("hr@example.com", "secret123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("hr@example.com"))
                .andExpect(jsonPath("$.role").value("hr"))
                .andExpect(jsonPath("$.status").value("pending"))
                .andReturn();

        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("access_token=").contains("HttpOnly");

        Cookie accessCookie = accessCookie(result);
        mockMvc.perform(get("/api/auth/me").cookie(accessCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("hr@example.com"))
                .andExpect(jsonPath("$.status").value("pending"));
    }

    @Test
    void rejectsWrongPasswordAndUnknownEmail() throws Exception {
        register("hr@example.com");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("hr@example.com", "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_credentials"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("missing@example.com", "secret123")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_credentials"));
    }

    @Test
    void recordsLoginOutcomeMetrics() throws Exception {
        register("metrics@example.com");

        double successBefore = meterRegistry.counter("auth.login", "outcome", "success").count();
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("metrics@example.com", "secret123")))
                .andExpect(status().isOk());
        assertThat(meterRegistry.counter("auth.login", "outcome", "success").count())
                .isEqualTo(successBefore + 1);

        double failureBefore =
                meterRegistry.counter("auth.login", "outcome", "invalid_credentials").count();
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("metrics@example.com", "wrong-password")))
                .andExpect(status().isUnauthorized());
        assertThat(meterRegistry.counter("auth.login", "outcome", "invalid_credentials").count())
                .isEqualTo(failureBefore + 1);
    }

    @Test
    void meRequiresAccessCookie() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));
    }

    @Test
    void meRejectsMalformedToken() throws Exception {
        mockMvc.perform(get("/api/auth/me").cookie(new Cookie("access_token", "garbage")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_token"));
    }

    @Test
    void blockedUserCannotLogin() throws Exception {
        register("blocked@example.com");
        jdbcTemplate.update("UPDATE users SET status = 'BLOCKED' WHERE email = ?", "blocked@example.com");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("blocked@example.com", "secret123")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.user_blocked"));
    }

    @Test
    void rejectsInvalidLoginPayload() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","password":""}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private void register(String email) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "HR User",
                                  "email": "%s",
                                  "password": "secret123",
                                  "company_name": "Corp"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated());
    }

    private String loginBody(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private Cookie accessCookie(MvcResult result) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotNull();

        String pair = setCookie.split(";", 2)[0];
        String[] parts = pair.split("=", 2);
        return new Cookie(parts[0], parts[1]);
    }
}
