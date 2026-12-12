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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;

class AuthPasswordIntegrationTest extends AbstractAuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM projection_outbox");
        jdbcTemplate.update("DELETE FROM sessions");
        jdbcTemplate.update("DELETE FROM user_contacts");
        jdbcTemplate.update("DELETE FROM users");

        jdbcTemplate.update(
                "INSERT INTO users (role, name, email, password_hash, company_name, status) "
                        + "VALUES ('HR', 'HR One', 'hr1@example.com', ?, 'Corp', 'ACTIVE')",
                passwordEncoder.encode("secret123"));
    }

    @Test
    void changesPasswordAndRevokesSessions() throws Exception {
        MvcResult login = login("hr1@example.com", "secret123");
        Cookie access = cookie(login, "access_token");
        Cookie refresh = cookie(login, "refresh_token");

        mockMvc.perform(post("/api/auth/change-password").cookie(access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"secret123","new_password":"newSecret456"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail").value("Đổi mật khẩu thành công, vui lòng đăng nhập lại"));

        mockMvc.perform(post("/api/auth/refresh").cookie(refresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_session"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"hr1@example.com","password":"secret123"}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"hr1@example.com","password":"newSecret456"}
                                """))
                .andExpect(status().isOk());

        Integer sessions = jdbcTemplate.queryForObject("SELECT count(*) FROM sessions", Integer.class);
        assertThat(sessions).isEqualTo(1);
    }

    @Test
    void rejectsWrongCurrentPassword() throws Exception {
        Cookie access = cookie(login("hr1@example.com", "secret123"), "access_token");

        mockMvc.perform(post("/api/auth/change-password").cookie(access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"wrong-pass","new_password":"newSecret456"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_current_password"));
    }

    @Test
    void rejectsSamePassword() throws Exception {
        Cookie access = cookie(login("hr1@example.com", "secret123"), "access_token");

        mockMvc.perform(post("/api/auth/change-password").cookie(access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"secret123","new_password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("auth.password_unchanged"));
    }

    @Test
    void rejectsWeakNewPassword() throws Exception {
        Cookie access = cookie(login("hr1@example.com", "secret123"), "access_token");

        mockMvc.perform(post("/api/auth/change-password").cookie(access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"secret123","new_password":"short"}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"current_password":"secret123","new_password":"newSecret456"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));

        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    private MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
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
