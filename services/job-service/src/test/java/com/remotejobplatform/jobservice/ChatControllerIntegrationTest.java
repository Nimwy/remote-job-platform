package com.remotejobplatform.jobservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

class ChatControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long javaJobId;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
        javaJobId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'java-developer'", Long.class);
    }

    @Test
    void chatReturnsAnswerAndCitationsWithStubProvider() throws Exception {
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm việc Java remote","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").isNotEmpty())
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.citations[0].url").value("/jobs/java-developer-" + javaJobId));
    }

    @Test
    void acceptsNineHistoryMessagesAndRejectsTen() throws Exception {
        String nine = historyJson(9);
        mockMvc.perform(post("/api/chat")
                        .header("X-Forwarded-For", "10.0.0.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hi\",\"locale\":\"vi\",\"history\":" + nine + "}"))
                .andExpect(status().isOk());

        String ten = historyJson(10);
        mockMvc.perform(post("/api/chat")
                        .header("X-Forwarded-For", "10.0.0.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"hi\",\"locale\":\"vi\",\"history\":" + ten + "}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private String historyJson(int count) {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String role = i % 2 == 0 ? "user" : "assistant";
            items.add("{\"role\":\"" + role + "\",\"content\":\"message " + i + "\"}");
        }
        return "[" + String.join(",", items) + "]";
    }
}
