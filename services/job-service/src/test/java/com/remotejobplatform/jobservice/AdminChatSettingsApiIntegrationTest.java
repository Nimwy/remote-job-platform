package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.web.servlet.MvcResult;

import com.sun.net.httpserver.HttpServer;

import jakarta.servlet.http.Cookie;

class AdminChatSettingsApiIntegrationTest extends AbstractIntegrationTest {

    private static final long ADMIN_ID = 9000L;
    private static final String RAW_KEY = "sk-secret-test-key-1234";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpServer server;
    private String baseUrl;
    private volatile int responseStatus;
    private volatile String responseBody;
    private final List<CapturedRequest> captured = new CopyOnWriteArrayList<>();

    private record CapturedRequest(String method, String path, String authorization, String body) {
    }

    @BeforeEach
    void setUp() throws IOException {
        jdbcTemplate.update("DELETE FROM chat_settings");
        captured.clear();
        responseStatus = 200;
        responseBody = """
                {"choices":[{"message":{"role":"assistant","content":"OK"}}]}
                """;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            captured.add(new CapturedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    body
            ));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus, bytes.length);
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
    }

    @Test
    void requiresAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/chat-settings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));

        mockMvc.perform(get("/api/admin/chat-settings")
                        .cookie(new Cookie("access_token", accessToken(4001L, "HR"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.forbidden_admin"));

        mockMvc.perform(post("/api/admin/chat-settings/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsStubSourceByDefault() throws Exception {
        mockMvc.perform(get("/api/admin/chat-settings").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("stub"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.provider").value("ollama"))
                .andExpect(jsonPath("$.api_key_configured").value(false));
    }

    @Test
    void externalProviderRequiresApiKeyBeforeTest() throws Exception {
        mockMvc.perform(post("/api/admin/chat-settings/test").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", null, null)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("chat.api_key_required"));
        assertThat(captured).isEmpty();
    }

    @Test
    void testsConnectionWithSelectedProviderAndHidesKey() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/admin/chat-settings/test").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.latency_ms").isNumber())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(RAW_KEY);
        assertThat(captured).hasSize(1);
        CapturedRequest request = captured.getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/v1/chat/completions");
        assertThat(request.authorization()).isEqualTo("Bearer " + RAW_KEY);
        assertThat(request.body()).contains("\"model\":\"test-model\"", "\"max_tokens\":8");
    }

    @Test
    void testConnectionFailureReturnsSafeErrorWithoutKey() throws Exception {
        responseStatus = 401;
        responseBody = "{\"error\":{\"message\":\"invalid " + RAW_KEY + "\"}}";

        MvcResult result = mockMvc.perform(post("/api/admin/chat-settings/test").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, null)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("chat.test_failed"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(RAW_KEY);
        assertThat(captured).hasSize(1);
    }

    @Test
    void putTestsBeforeSavingAndStoresEncryptedKey() throws Exception {
        responseStatus = 500;
        responseBody = "{\"error\":\"boom\"}";
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, true)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("chat.test_failed"));
        assertThat(countSettings()).isZero();

        responseStatus = 200;
        responseBody = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"OK\"}}]}";
        MvcResult saved = mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("openai"))
                .andExpect(jsonPath("$.base_url").value(baseUrl))
                .andExpect(jsonPath("$.model").value("test-model"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.tool_calling_enabled").value(true))
                .andExpect(jsonPath("$.api_key_configured").value(true))
                .andExpect(jsonPath("$.api_key_masked").isNotEmpty())
                .andExpect(jsonPath("$.source").value("db"))
                .andReturn();

        assertThat(saved.getResponse().getContentAsString()).doesNotContain(RAW_KEY);
        assertThat(captured).hasSize(2);
        assertThat(captured.getLast().authorization()).isEqualTo("Bearer " + RAW_KEY);

        String encrypted = jdbcTemplate.queryForObject(
                "SELECT api_key_encrypted FROM chat_settings WHERE id = 1", String.class);
        assertThat(encrypted).isNotBlank().isNotEqualTo(RAW_KEY).doesNotContain(RAW_KEY);
        Long updatedBy = jdbcTemplate.queryForObject(
                "SELECT updated_by FROM chat_settings WHERE id = 1", Long.class);
        assertThat(updatedBy).isEqualTo(ADMIN_ID);

        MvcResult fetched = mockMvc.perform(get("/api/admin/chat-settings").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("db"))
                .andExpect(jsonPath("$.api_key_configured").value(true))
                .andReturn();
        assertThat(fetched.getResponse().getContentAsString()).doesNotContain(RAW_KEY);
    }

    @Test
    void putPersistsToolCallingToggle() throws Exception {
        String body = """
                {"provider":"openai","base_url":"%s","model":"test-model","api_key":"%s",
                 "enabled":true,"tool_calling_enabled":false}
                """.formatted(baseUrl, RAW_KEY);
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tool_calling_enabled").value(false));

        Boolean saved = jdbcTemplate.queryForObject(
                "SELECT tool_calling_enabled FROM chat_settings WHERE id = 1", Boolean.class);
        assertThat(saved).isFalse();

        mockMvc.perform(get("/api/admin/chat-settings").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tool_calling_enabled").value(false));

        // Client cũ không gửi tool_calling_enabled -> giữ giá trị hiện có.
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model-2", "", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("test-model-2"))
                .andExpect(jsonPath("$.tool_calling_enabled").value(false));
    }

    @Test
    void putWithBlankKeyKeepsExistingKeyForSameProvider() throws Exception {
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, true)))
                .andExpect(status().isOk());
        captured.clear();

        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model-2", "", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("test-model-2"))
                .andExpect(jsonPath("$.api_key_configured").value(true));

        assertThat(captured).hasSize(1);
        assertThat(captured.getFirst().authorization()).isEqualTo("Bearer " + RAW_KEY);
        assertThat(captured.getFirst().body()).contains("\"model\":\"test-model-2\"");
    }

    @Test
    void putSwitchingProviderWithBlankKeyIsRejected() throws Exception {
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("openai", baseUrl, "test-model", RAW_KEY, true)))
                .andExpect(status().isOk());
        captured.clear();

        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("deepseek", baseUrl, "deepseek-chat", "", true)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("chat.api_key_required"));

        assertThat(captured).isEmpty();
        String provider = jdbcTemplate.queryForObject(
                "SELECT provider FROM chat_settings WHERE id = 1", String.class);
        assertThat(provider).isEqualTo("openai");
    }

    @Test
    void ollamaCanSaveWithoutApiKey() throws Exception {
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("ollama", baseUrl, "qwen2.5:3b", null, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("ollama"))
                .andExpect(jsonPath("$.api_key_configured").value(false))
                .andExpect(jsonPath("$.source").value("db"));

        assertThat(captured).hasSize(1);
        assertThat(captured.getFirst().authorization()).isNull();
        String encrypted = jdbcTemplate.queryForObject(
                "SELECT api_key_encrypted FROM chat_settings WHERE id = 1", String.class);
        assertThat(encrypted).isNull();
    }

    @Test
    void resetRemovesDbConfiguration() throws Exception {
        mockMvc.perform(put("/api/admin/chat-settings").cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(configJson("ollama", baseUrl, "qwen2.5:3b", null, true)))
                .andExpect(status().isOk());
        assertThat(countSettings()).isEqualTo(1);

        mockMvc.perform(delete("/api/admin/chat-settings").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("stub"))
                .andExpect(jsonPath("$.enabled").value(false));

        assertThat(countSettings()).isZero();
    }

    private Cookie adminCookie() {
        return new Cookie("access_token", accessToken(ADMIN_ID, "ADMIN"));
    }

    private int countSettings() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM chat_settings", Integer.class);
        return count == null ? 0 : count;
    }

    private String configJson(String provider, String url, String model, String apiKey, Boolean enabled) {
        StringBuilder json = new StringBuilder("{\"provider\":\"").append(provider)
                .append("\",\"base_url\":\"").append(url)
                .append("\",\"model\":\"").append(model).append("\"");
        if (apiKey != null) {
            json.append(",\"api_key\":\"").append(apiKey).append("\"");
        }
        if (enabled != null) {
            json.append(",\"enabled\":").append(enabled);
        }
        return json.append("}").toString();
    }
}
