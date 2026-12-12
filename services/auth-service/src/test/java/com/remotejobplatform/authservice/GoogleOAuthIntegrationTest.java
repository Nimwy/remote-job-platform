package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;

class GoogleOAuthIntegrationTest extends AbstractAuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM projection_outbox");
        jdbcTemplate.update("DELETE FROM sessions");
        jdbcTemplate.update("DELETE FROM user_contacts");
        jdbcTemplate.update("DELETE FROM users");
    }

    @Test
    void loginRedirectsToGoogleWithStateCookie() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/google/login"))
                .andExpect(status().isFound())
                .andReturn();

        String location = result.getResponse().getHeader("Location");
        assertThat(location)
                .contains("client_id=test-client-id")
                .contains("response_type=code")
                .contains("state=")
                .contains("redirect_uri=http");

        assertThat(result.getResponse().getHeaders("Set-Cookie"))
                .anySatisfy(cookie -> assertThat(cookie).contains("oauth_state="));
    }

    @Test
    void callbackCreatesPendingHrAndSetsAuthCookies() throws Exception {
        MvcResult login = mockMvc.perform(get("/api/auth/google/login"))
                .andExpect(status().isFound())
                .andReturn();
        Cookie state = cookie(login, "oauth_state");

        MvcResult callback = mockMvc.perform(get("/api/auth/google/callback")
                        .param("code", "test-code")
                        .param("state", state.getValue())
                        .cookie(state))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "http://localhost:3000"))
                .andReturn();

        assertThat(callback.getResponse().getHeaders("Set-Cookie"))
                .anySatisfy(cookie -> assertThat(cookie).contains("access_token="));
        assertThat(callback.getResponse().getHeaders("Set-Cookie"))
                .anySatisfy(cookie -> assertThat(cookie).contains("refresh_token="));

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM users WHERE email = ?", String.class, "google.hr@example.com");
        String googleId = jdbcTemplate.queryForObject(
                "SELECT google_id FROM users WHERE email = ?", String.class, "google.hr@example.com");
        assertThat(status).isEqualTo("PENDING");
        assertThat(googleId).isEqualTo("google-sub-1");
    }

    @Test
    void repeatedLoginReusesExistingGoogleUser() throws Exception {
        completeCallback();
        completeCallback();

        Integer users = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE google_id = 'google-sub-1'", Integer.class);
        assertThat(users).isEqualTo(1);
    }

    @Test
    void linksGoogleToExistingEmailAccount() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO users (role, name, email, password_hash, company_name, status) "
                        + "VALUES ('HR', 'Existing', 'google.hr@example.com', 'x', 'Corp', 'ACTIVE')");

        completeCallback();

        String googleId = jdbcTemplate.queryForObject(
                "SELECT google_id FROM users WHERE email = 'google.hr@example.com'", String.class);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM users WHERE email = 'google.hr@example.com'", String.class);
        assertThat(googleId).isEqualTo("google-sub-1");
        assertThat(status).isEqualTo("ACTIVE");

        Integer users = jdbcTemplate.queryForObject("SELECT count(*) FROM users", Integer.class);
        assertThat(users).isEqualTo(1);
    }

    @Test
    void rejectedWhenStateMissingOrMismatched() throws Exception {
        mockMvc.perform(get("/api/auth/google/callback").param("code", "test-code"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("auth.google_state_invalid"));

        MvcResult login = mockMvc.perform(get("/api/auth/google/login")).andReturn();
        Cookie state = cookie(login, "oauth_state");

        mockMvc.perform(get("/api/auth/google/callback")
                        .param("code", "test-code")
                        .param("state", "tampered")
                        .cookie(state))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("auth.google_state_invalid"));
    }

    @Test
    void rejectedWhenCodeMissing() throws Exception {
        MvcResult login = mockMvc.perform(get("/api/auth/google/login")).andReturn();
        Cookie state = cookie(login, "oauth_state");

        mockMvc.perform(get("/api/auth/google/callback")
                        .param("state", state.getValue())
                        .cookie(state))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("auth.google_missing_code"));
    }

    @Test
    void blockedGoogleUserCannotLogin() throws Exception {
        completeCallback();
        jdbcTemplate.update(
                "UPDATE users SET status = 'BLOCKED' WHERE email = 'google.hr@example.com'");

        MvcResult login = mockMvc.perform(get("/api/auth/google/login")).andReturn();
        Cookie state = cookie(login, "oauth_state");

        mockMvc.perform(get("/api/auth/google/callback")
                        .param("code", "test-code")
                        .param("state", state.getValue())
                        .cookie(state))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.user_blocked"));
    }

    private void completeCallback() throws Exception {
        MvcResult login = mockMvc.perform(get("/api/auth/google/login"))
                .andExpect(status().isFound())
                .andReturn();
        Cookie state = cookie(login, "oauth_state");

        mockMvc.perform(get("/api/auth/google/callback")
                        .param("code", "test-code")
                        .param("state", state.getValue())
                        .cookie(state))
                .andExpect(status().isFound());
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
