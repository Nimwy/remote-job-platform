package com.remotejobplatform.authservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

class HrProfileIntegrationTest extends AbstractAuthIntegrationTest {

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

        insertUser("HR", "HR One", "hr1@example.com", "secret123", "Corp One", "ACTIVE");
        insertUser("HR", "HR Pending", "hr2@example.com", "secret123", "Corp Two", "PENDING");
    }

    @Test
    void returnsProfileWithEmptyContacts() throws Exception {
        Cookie hr = login("hr1@example.com", "secret123");

        mockMvc.perform(get("/api/hr/profile").cookie(hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("hr1@example.com"))
                .andExpect(jsonPath("$.company_name").value("Corp One"))
                .andExpect(jsonPath("$.avatar").doesNotExist())
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.profile_version").value(0))
                .andExpect(jsonPath("$.contacts.length()").value(0));
    }

    @Test
    void updatesProfileContactsAndQueuesProjection() throws Exception {
        Cookie hr = login("hr1@example.com", "secret123");

        mockMvc.perform(patch("/api/hr/profile").cookie(hr)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "HR One Updated",
                                  "company_name": "Corp New",
                                  "avatar": "https://cdn.example.com/avatar.png",
                                  "contacts": [
                                    { "channel": "email", "value": "hr@corp.vn" },
                                    { "channel": "phone", "value": "0901234567" }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("HR One Updated"))
                .andExpect(jsonPath("$.company_name").value("Corp New"))
                .andExpect(jsonPath("$.avatar").value("https://cdn.example.com/avatar.png"))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.contacts.length()").value(2));

        Integer contactRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_contacts WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                Integer.class, "hr1@example.com");
        assertThat(contactRows).isEqualTo(2);

        String outbox = jdbcTemplate.queryForObject(
                "SELECT account_status || ':' || profile_version FROM projection_outbox "
                        + "WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                String.class, "hr1@example.com");
        assertThat(outbox).isEqualTo("ACTIVE:1");
    }

    @Test
    void replacesContactsInsteadOfAppending() throws Exception {
        Cookie hr = login("hr1@example.com", "secret123");

        mockMvc.perform(patch("/api/hr/profile").cookie(hr)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contacts":[{"channel":"email","value":"a@corp.vn"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contacts.length()").value(1));

        mockMvc.perform(patch("/api/hr/profile").cookie(hr)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contacts":[{"channel":"telegram","value":"@corp_hr"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contacts.length()").value(1))
                .andExpect(jsonPath("$.contacts[0].channel").value("telegram"));

        String channels = jdbcTemplate.queryForObject(
                "SELECT string_agg(channel, ',') FROM user_contacts "
                        + "WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                String.class, "hr1@example.com");
        assertThat(channels).isEqualTo("telegram");
    }

    @Test
    void noopUpdateDoesNotBumpVersion() throws Exception {
        Cookie hr = login("hr1@example.com", "secret123");

        mockMvc.perform(patch("/api/hr/profile").cookie(hr)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"company_name":"Corp One"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_version").value(0));

        Integer outboxRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM projection_outbox", Integer.class);
        assertThat(outboxRows).isZero();
    }

    @Test
    void rejectsInvalidContactChannelAndDuplicates() throws Exception {
        Cookie hr = login("hr1@example.com", "secret123");

        mockMvc.perform(patch("/api/hr/profile").cookie(hr)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contacts":[{"channel":"fax","value":"123"}]}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));

        mockMvc.perform(patch("/api/hr/profile").cookie(hr)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contacts":[
                                  {"channel":"email","value":"a@corp.vn"},
                                  {"channel":"email","value":"b@corp.vn"}
                                ]}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void pendingHrCannotAccessProfile() throws Exception {
        insertUser("HR", "HR Three", "hr3@example.com", "secret123", "Corp", "PENDING");
        Cookie hr = login("hr3@example.com", "secret123");

        mockMvc.perform(get("/api/hr/profile").cookie(hr))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.hr_not_active"));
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
