package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.sun.net.httpserver.HttpServer;

class ChatStreamApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpServer server;
    private String baseUrl;
    private Long javaJobId;
    private volatile String providerResponseBody;
    private final CopyOnWriteArrayList<String> requestBodies = new CopyOnWriteArrayList<>();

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
        providerResponseBody = """
                data: {"choices":[{"delta":{"role":"assistant"}}]}

                data: {"choices":[{"delta":{"content":"Xin "}}]}

                data: {"choices":[{"delta":{"content":"chào"}}]}

                data: [DONE]

                """;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(body);
            byte[] bytes = providerResponseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream;charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        jdbcTemplate.update("""
                INSERT INTO chat_settings
                    (id, provider, base_url, model, api_key_encrypted, enabled, tool_calling_enabled, updated_at)
                VALUES (1, 'openai', ?, 'test-model', NULL, true, false, now())
                """, baseUrl);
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
    void streamsProviderDeltasThroughSseAndPersists() throws Exception {
        MvcResult completed = performStream("10.0.9.1");

        String body = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:status", "\"stage\":\"thinking\"")
                .contains("event:delta", "\"text\":\"Xin \"", "\"text\":\"chào\"")
                .contains("event:done", "\"answer\":\"Xin chào\"", "\"mode\":\"RAG\"");
        assertThat(body).doesNotContain("event:replace");
        assertThat(requestBodies).hasSize(1);
        assertThat(requestBodies.getFirst()).contains("\"stream\":true");

        Map<String, Object> assistant = jdbcTemplate.queryForMap("""
                SELECT * FROM chat_messages WHERE role = 'assistant' ORDER BY id DESC LIMIT 1
                """);
        assertThat(assistant.get("content")).isEqualTo("Xin chào");
        assertThat(assistant.get("mode")).isEqualTo("RAG");
        assertThat(String.valueOf(assistant.get("request_meta"))).contains("\"streamed\": true");
        assertThat(String.valueOf(assistant.get("citations"))).contains("java-developer-" + javaJobId);
    }

    @Test
    void replacesUnsafeProviderDeltaWithGuardrailFallbackAtEndOfStream() throws Exception {
        providerResponseBody = """
                data: {"choices":[{"delta":{"content":"Công ty: Test Corp\\n"}}]}

                data: {"choices":[{"delta":{"content":"Lương: 1000 - 2000 USD"}}]}

                data: [DONE]

                """;

        MvcResult completed = performStream("10.0.9.2");

        String body = completed.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:delta", "Công ty: Test Corp")
                .contains("event:replace", "\"reason\":\"raw_dump\"")
                .contains("event:done", "Java Developer", "\"mode\":\"RAG\"");
        Map<String, Object> assistant = jdbcTemplate.queryForMap("""
                SELECT * FROM chat_messages WHERE role = 'assistant' ORDER BY id DESC LIMIT 1
                """);
        assertThat(String.valueOf(assistant.get("content")))
                .contains("Java Developer")
                .doesNotContain("Công ty:", "Lương:");
        assertThat(String.valueOf(assistant.get("request_meta")))
                .contains("\"streamed\": true", "\"guardrail_fallback\": \"raw_dump\"");
    }

    private MvcResult performStream(String forwardedFor) throws Exception {
        MvcResult started = mockMvc.perform(post("/api/chat/stream")
                        .header("X-Forwarded-For", forwardedFor)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm job Java","locale":"vi"}
                                """))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(10000);
        MvcResult completed = mockMvc.perform(asyncDispatch(started)).andReturn();
        assertThat(completed.getResponse().getStatus()).isEqualTo(200);
        assertThat(completed.getResponse().getContentType()).contains("text/event-stream");
        return completed;
    }
}
