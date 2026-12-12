package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;

class ProjectionOutboxIntegrationTest extends AbstractAuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Long pendingHrId;
    private Long activeHrId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM projection_outbox");
        jdbcTemplate.update("DELETE FROM sessions");
        jdbcTemplate.update("DELETE FROM users");

        insertUser("ADMIN", "Admin", "admin@example.com", "admin12345", null, "ACTIVE");
        pendingHrId = insertUser("HR", "HR One", "hr1@example.com", "secret123", "Corp One", "PENDING");
        activeHrId = insertUser("HR", "HR Two", "hr2@example.com", "secret123", "Corp Two", "ACTIVE");
    }

    @Test
    void approveWritesOutboxAndBumpsProfileVersion() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(post("/api/admin/users/{id}/approve", pendingHrId).cookie(admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.projection_sync").value("QUEUED"));

        assertThat(profileVersion("hr1@example.com")).isEqualTo(1);

        String outboxStatus = jdbcTemplate.queryForObject(
                "SELECT account_status || ':' || status FROM projection_outbox WHERE user_id = ?",
                String.class, pendingHrId);
        assertThat(outboxStatus).isEqualTo("ACTIVE:PENDING");

        Integer attempts = jdbcTemplate.queryForObject(
                "SELECT attempts FROM projection_outbox WHERE user_id = ?", Integer.class, pendingHrId);
        assertThat(attempts).isGreaterThanOrEqualTo(1);
    }

    @Test
    void blockWritesBlockedSnapshotToOutbox() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(post("/api/admin/users/{id}/block", activeHrId).cookie(admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("blocking"))
                .andExpect(jsonPath("$.profile_version").value(1));

        String outboxStatus = jdbcTemplate.queryForObject(
                "SELECT account_status || ':' || status FROM projection_outbox WHERE user_id = ?",
                String.class, activeHrId);
        assertThat(outboxStatus).isEqualTo("BLOCKED:PENDING");
    }

    @Test
    void republishReplacesPreviousSnapshotInsteadOfDuplicating() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(post("/api/admin/users/{id}/approve", pendingHrId).cookie(admin))
                .andExpect(status().isAccepted());
        mockMvc.perform(post("/api/admin/users/{id}/block", pendingHrId).cookie(admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("blocking"))
                .andExpect(jsonPath("$.profile_version").value(2));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM projection_outbox WHERE user_id = ?", Integer.class, pendingHrId);
        assertThat(rows).isEqualTo(1);

        String outboxStatus = jdbcTemplate.queryForObject(
                "SELECT account_status || ':' || profile_version FROM projection_outbox WHERE user_id = ?",
                String.class, pendingHrId);
        assertThat(outboxStatus).isEqualTo("BLOCKED:2");
    }

    @Test
    void failedSyncKeepsRetrySchedule() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(post("/api/admin/users/{id}/approve", pendingHrId).cookie(admin))
                .andExpect(status().isAccepted());

        String nextAttempt = jdbcTemplate.queryForObject(
                "SELECT next_attempt_at::text FROM projection_outbox WHERE user_id = ?",
                String.class, pendingHrId);
        assertThat(nextAttempt).isNotNull();

        String error = jdbcTemplate.queryForObject(
                "SELECT last_error FROM projection_outbox WHERE user_id = ?", String.class, pendingHrId);
        assertThat(error).isNotBlank();
    }

    private Long insertUser(String role, String name, String email, String password,
                            String companyName, String status) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO users (role, name, email, password_hash, company_name, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class,
                role, name, email, passwordEncoder.encode(password), companyName, status
        );
    }

    private long profileVersion(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT profile_version FROM users WHERE email = ?", Long.class, email);
    }

    private Cookie login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();

        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            String pair = header.split(";", 2)[0];
            if (pair.startsWith("access_token=")) {
                return new Cookie("access_token", pair.substring("access_token=".length()));
            }
        }
        throw new AssertionError("Missing access_token cookie");
    }
}
