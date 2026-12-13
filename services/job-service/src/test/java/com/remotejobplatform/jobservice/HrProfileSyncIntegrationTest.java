package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import io.micrometer.core.instrument.MeterRegistry;

class HrProfileSyncIntegrationTest extends AbstractIntegrationTest {

    private static final String TOKEN = "test-internal-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        new JobTestData(jdbcTemplate).clean();
    }

    @Test
    void rejectsMissingOrInvalidInternalToken() throws Exception {
        mockMvc.perform(put("/internal/hr-profiles/2001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("internal.unauthorized"));

        mockMvc.perform(put("/internal/hr-profiles/2001")
                        .header("X-Internal-Token", "wrong")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("internal.unauthorized"));
    }

    @Test
    void insertsProjectionWithContacts() throws Exception {
        double appliedBefore =
                meterRegistry.counter("job.projection.sync", "result", "APPLIED").count();

        putSnapshot(2001, snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hr_user_id").value(2001))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.result").value("APPLIED"));

        assertThat(count("SELECT count(*) FROM hr_profiles WHERE hr_user_id = 2001")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM hr_profile_contacts WHERE hr_user_id = 2001")).isEqualTo(1);
        assertThat(meterRegistry.counter("job.projection.sync", "result", "APPLIED").count())
                .isEqualTo(appliedBefore + 1);
    }

    @Test
    void sameVersionAndSamePayloadIsNoOp() throws Exception {
        String body = snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com");

        putSnapshot(2001, body).andExpect(status().isOk());
        putSnapshot(2001, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("NO_OP"));
    }

    @Test
    void sameVersionWithDifferentPayloadConflicts() throws Exception {
        putSnapshot(2001, snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com"))
                .andExpect(status().isOk());

        putSnapshot(2001, snapshot(1, "Other Corp", "ACTIVE", "email", "hr@example.com"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("projection.version_conflict"));
    }

    @Test
    void olderVersionIsStale() throws Exception {
        putSnapshot(2001, snapshot(2, "Corp", "ACTIVE", "email", "hr@example.com"))
                .andExpect(status().isOk());

        putSnapshot(2001, snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("projection.stale_version"));
    }

    @Test
    void newerVersionUpdatesProfileAndReplacesContacts() throws Exception {
        putSnapshot(2001, snapshot(1, "Corp", "ACTIVE", "email", "hr@example.com"))
                .andExpect(status().isOk());

        putSnapshot(2001, snapshot(2, "New Corp", "BLOCKED", "phone", "0901234567"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("APPLIED"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT company_name FROM hr_profiles WHERE hr_user_id = 2001",
                String.class)).isEqualTo("New Corp");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT account_status FROM hr_profiles WHERE hr_user_id = 2001",
                String.class)).isEqualTo("BLOCKED");
        assertThat(count("SELECT count(*) FROM hr_profile_contacts WHERE hr_user_id = 2001")).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT channel FROM hr_profile_contacts WHERE hr_user_id = 2001",
                String.class)).isEqualTo("phone");
    }

    @Test
    void rejectsInvalidAccountStatus() throws Exception {
        putSnapshot(2001, snapshot(1, "Corp", "UNKNOWN", "email", "hr@example.com"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void rejectsDuplicateContactChannel() throws Exception {
        String body = """
                {
                  "profile_version": 1,
                  "company_name": "Corp",
                  "account_status": "ACTIVE",
                  "contacts": [
                    { "channel": "email", "value": "a@example.com" },
                    { "channel": "email", "value": "b@example.com" }
                  ]
                }
                """;

        putSnapshot(2001, body)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private ResultActions putSnapshot(long hrUserId, String body) throws Exception {
        return mockMvc.perform(put("/internal/hr-profiles/{hrUserId}", hrUserId)
                .header("X-Internal-Token", TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String snapshot(long version, String companyName, String accountStatus,
                            String channel, String value) {
        return """
                {
                  "profile_version": %d,
                  "company_name": "%s",
                  "account_status": "%s",
                  "contacts": [
                    { "channel": "%s", "value": "%s" }
                  ]
                }
                """.formatted(version, companyName, accountStatus, channel, value);
    }

    private Long count(String sql) {
        return jdbcTemplate.queryForObject(sql, Long.class);
    }
}
