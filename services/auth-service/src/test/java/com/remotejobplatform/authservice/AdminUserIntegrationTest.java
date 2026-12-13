package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

class AdminUserIntegrationTest extends AbstractAuthIntegrationTest {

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
        jdbcTemplate.update("DELETE FROM sessions");
        jdbcTemplate.update("DELETE FROM users");

        insertUser("ADMIN", "Admin", "admin@example.com", "admin12345", null, "ACTIVE");
        pendingHrId = insertUser("HR", "HR One", "hr1@example.com", "secret123", "Corp One", "PENDING");
        activeHrId = insertUser("HR", "HR Two", "hr2@example.com", "secret123", "Corp Two", "ACTIVE");
    }

    @Test
    void listsAndFiltersHrUsers() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(get("/api/admin/users").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(20))
                .andExpect(jsonPath("$.total_pages").value(1))
                .andExpect(jsonPath("$.items[0].job_count").value(nullValue()));

        mockMvc.perform(get("/api/admin/users").param("status", "pending").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].email").value("hr1@example.com"));

        mockMvc.perform(get("/api/admin/users").param("search", "hr2").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].email").value("hr2@example.com"));
    }

    @Test
    void approvesPendingHr() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(post("/api/admin/users/{id}/approve", pendingHrId).cookie(admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.projection_sync").value("QUEUED"));

        assertThat(dbStatus("hr1@example.com")).isEqualTo("ACTIVE");

        mockMvc.perform(post("/api/admin/users/{id}/approve", pendingHrId).cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("user.only_pending_can_approve"));
    }

    @Test
    void blocksHrAndRevokesSessions() throws Exception {
        MvcResult hrLogin = loginResult("hr2@example.com", "secret123");
        Cookie hrRefresh = cookie(hrLogin, "refresh_token");

        Cookie admin = login("admin@example.com", "admin12345");
        mockMvc.perform(post("/api/admin/users/{id}/block", activeHrId).cookie(admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("blocking"));

        assertThat(dbStatus("hr2@example.com")).isEqualTo("BLOCKING");

        mockMvc.perform(post("/api/auth/refresh").cookie(hrRefresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_session"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"hr2@example.com","password":"secret123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.user_blocked"));
    }

    @Test
    void unblocksHr() throws Exception {
        jdbcTemplate.update("UPDATE users SET status = 'BLOCKED' WHERE id = ?", activeHrId);

        Cookie admin = login("admin@example.com", "admin12345");
        mockMvc.perform(post("/api/admin/users/{id}/unblock", activeHrId).cookie(admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("unblocking"));

        assertThat(dbStatus("hr2@example.com")).isEqualTo("UNBLOCKING");
    }

    @Test
    void rejectsNonAdminAndAnonymous() throws Exception {
        Cookie hr = login("hr2@example.com", "secret123");

        mockMvc.perform(get("/api/admin/users").cookie(hr))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.forbidden_admin"));

        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));
    }

    @Test
    void rejectsInvalidStatusFilter() throws Exception {
        Cookie admin = login("admin@example.com", "admin12345");

        mockMvc.perform(get("/api/admin/users").param("status", "unknown").cookie(admin))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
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

    private Cookie login(String email, String password) throws Exception {
        return cookie(loginResult(email, password), "access_token");
    }

    private MvcResult loginResult(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String dbStatus(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM users WHERE email = ?", String.class, email);
    }

    private Cookie cookie(MvcResult result, String name) {
        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            String pair = header.split(";", 2)[0];
            if (pair.startsWith(name + "=")) {
                return new Cookie(name, pair.substring(name.length() + 1));
            }
        }
        throw new AssertionError("Missing cookie " + name);
    }
}
