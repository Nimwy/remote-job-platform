package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.sun.net.httpserver.HttpServer;

class ChatToolCallingApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpServer server;
    private String baseUrl;
    private Long javaJobId;
    private final List<String> requestBodies = new CopyOnWriteArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
        jdbcTemplate.update("DELETE FROM chat_settings");
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
        javaJobId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'java-developer'", Long.class);
        requestBodies.clear();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(body);
            String reply;
            if (body.contains("\"tool_call_id\"")) {
                reply = """
                        {"choices":[{"message":{"role":"assistant",
                          "content":"Có 1 job Java phù hợp."}}]}
                        """;
            } else if (body.contains("\"tools\"")) {
                reply = """
                        {"choices":[{"finish_reason":"tool_calls","message":{
                          "role":"assistant","content":null,
                          "tool_calls":[{"id":"call_api_1","type":"function",
                            "function":{"name":"search_jobs",
                              "arguments":"{\\"query\\":\\"Java\\"}"}}]
                        }}]}
                        """;
            } else {
                reply = """
                        {"choices":[{"message":{"role":"assistant",
                          "content":"RAG answer"}}]}
                        """;
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        jdbcTemplate.update("DELETE FROM chat_settings");
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
    }

    @Test
    void externalProviderCallsSearchJobsToolAndReturnsToolCitations() throws Exception {
        saveSettings(true);
        Integer viewsBefore = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, javaJobId);

        mockMvc.perform(post("/api/chat")
                        .header("X-Forwarded-For", "10.0.5.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm job Java","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Có 1 job Java phù hợp."))
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.citations[0].url").value("/jobs/java-developer-" + javaJobId));

        assertThat(requestBodies).hasSize(2);
        assertThat(requestBodies.get(0))
                .contains("\"tools\":[", "\"tool_choice\":\"auto\"", "search_jobs");
        assertThat(requestBodies.get(1))
                .contains("\"tool_call_id\":\"call_api_1\"", "java-developer");

        Integer viewsAfter = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, javaJobId);
        assertThat(viewsAfter).isEqualTo(viewsBefore);
    }

    @Test
    void toggleOffFallsBackToRagWithoutTools() throws Exception {
        saveSettings(false);

        mockMvc.perform(post("/api/chat")
                        .header("X-Forwarded-For", "10.0.5.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm job Java","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("RAG answer"))
                .andExpect(jsonPath("$.citations[0].url").value("/jobs/java-developer-" + javaJobId));

        assertThat(requestBodies).hasSize(1);
        assertThat(requestBodies.getFirst())
                .doesNotContain("\"tools\"", "\"tool_choice\"");
    }

    @Test
    void countQuestionStillAnswersDeterministicallyWithoutCallingProvider() throws Exception {
        saveSettings(true);

        mockMvc.perform(post("/api/chat")
                        .header("X-Forwarded-For", "10.0.5.3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Có bao nhiêu job Java?","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", org.hamcrest.Matchers.containsString("**1**")))
                .andExpect(jsonPath("$.degraded").value(false));

        assertThat(requestBodies).isEmpty();
    }

    private void saveSettings(boolean toolCallingEnabled) {
        jdbcTemplate.update("""
                INSERT INTO chat_settings
                    (id, provider, base_url, model, api_key_encrypted, enabled, tool_calling_enabled, updated_at)
                VALUES (1, 'openai', ?, 'test-model', NULL, true, ?, now())
                """, baseUrl, toolCallingEnabled);
    }
}
