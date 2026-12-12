package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;

class AuthRefreshLogoutIntegrationTest extends AbstractAuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM sessions");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void refreshRotatesRefreshTokenAndIssuesNewAccessToken() throws Exception {
        register("hr@example.com");
        MvcResult login = login("hr@example.com", "secret123");
        Cookie oldAccess = cookie(login, "access_token");
        Cookie oldRefresh = cookie(login, "refresh_token");

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh").cookie(oldRefresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail").value("Đã làm mới phiên"))
                .andReturn();

        Cookie newAccess = cookie(refreshed, "access_token");
        Cookie newRefresh = cookie(refreshed, "refresh_token");
        assertThat(newRefresh.getValue()).isNotEqualTo(oldRefresh.getValue());
        assertThat(newAccess.getValue()).isNotEqualTo(oldAccess.getValue());

        mockMvc.perform(get("/api/auth/me").cookie(newAccess))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("hr@example.com"));

        mockMvc.perform(post("/api/auth/refresh").cookie(oldRefresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_session"));
    }

    @Test
    void refreshRequiresRefreshCookie() throws Exception {
        mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_session"));
    }

    @Test
    void refreshRejectsExpiredSession() throws Exception {
        register("hr@example.com");
        MvcResult login = login("hr@example.com", "secret123");
        Cookie refresh = cookie(login, "refresh_token");

        jdbcTemplate.update("UPDATE sessions SET expires_at = now() - interval '1 minute'");

        mockMvc.perform(post("/api/auth/refresh").cookie(refresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.session_expired"));
    }

    @Test
    void logoutRevokesRefreshTokenAndClearsCookies() throws Exception {
        register("hr@example.com");
        MvcResult login = login("hr@example.com", "secret123");
        Cookie refresh = cookie(login, "refresh_token");

        MvcResult logout = mockMvc.perform(post("/api/auth/logout").cookie(refresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail").value("Đã đăng xuất"))
                .andReturn();

        Collection<String> setCookies = logout.getResponse().getHeaders("Set-Cookie");
        assertThat(setCookies).anySatisfy(header -> assertThat(header).contains("access_token="));
        assertThat(setCookies).anySatisfy(header -> assertThat(header).contains("refresh_token="));

        mockMvc.perform(post("/api/auth/refresh").cookie(refresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_session"));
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
