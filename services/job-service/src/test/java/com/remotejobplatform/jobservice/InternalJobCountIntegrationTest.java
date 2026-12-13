package com.remotejobplatform.jobservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

class InternalJobCountIntegrationTest extends AbstractIntegrationTest {

    private static final String TOKEN = "test-internal-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void returnsCountsIncludingZeroForUnknownHr() throws Exception {
        long hr1001 = countFor(1001L);
        long hr1002 = countFor(1002L);

        mockMvc.perform(post("/internal/hr-profiles/job-counts")
                        .header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"hr_user_ids":[1001,1002,9999]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.1001").value(hr1001))
                .andExpect(jsonPath("$.counts.1002").value(hr1002))
                .andExpect(jsonPath("$.counts.9999").value(0));
    }

    @Test
    void rejectsMissingOrInvalidToken() throws Exception {
        mockMvc.perform(post("/internal/hr-profiles/job-counts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hr_user_ids\":[1001]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("internal.unauthorized"));

        mockMvc.perform(post("/internal/hr-profiles/job-counts")
                        .header("X-Internal-Token", "wrong")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hr_user_ids\":[1001]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTooManyIds() throws Exception {
        List<String> ids = java.util.stream.LongStream.rangeClosed(1, 101)
                .mapToObj(String::valueOf)
                .toList();

        mockMvc.perform(post("/internal/hr-profiles/job-counts")
                        .header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"hr_user_ids\":[" + String.join(",", ids) + "]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private long countFor(long hrUserId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM jobs WHERE hr_user_id = ?", Long.class, hrUserId);
        return count == null ? 0 : count;
    }
}
