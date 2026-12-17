package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolCall;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolMessage;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolSpec;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolTurn;
import com.sun.net.httpserver.HttpServer;

class OpenAiCompatibleChatProviderToolTest {

    private HttpServer server;
    private OpenAiCompatibleChatProvider provider;
    private final List<String> requestBodies = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();
    private volatile String responseBody;
    private volatile int responseStatus;

    @BeforeEach
    void setUp() throws IOException {
        requestBodies.clear();
        authorizations.clear();
        responseStatus = 200;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(body);
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        provider = new OpenAiCompatibleChatProvider(new ChatProviderConfig(
                "openai", baseUrl, "test-model", "sk-test-key", 5000, true));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void serializesToolsAndParsesToolCalls() {
        responseBody = """
                {"choices":[{"finish_reason":"tool_calls","message":{
                  "role":"assistant","content":null,
                  "tool_calls":[{"id":"call_1","type":"function",
                    "function":{"name":"search_jobs","arguments":"{\\"query\\":\\"Java\\"}"}}]
                }}]}
                """;
        ToolSpec spec = new ToolSpec(
                "search_jobs", "Search public jobs", Map.of("type", "object", "properties", Map.of()));

        ToolTurn turn = provider.completeWithTools(
                "system prompt",
                List.of(ToolMessage.of("user", "Tìm job Java")),
                List.of(spec));

        assertThat(turn.content()).isNull();
        assertThat(turn.hasToolCalls()).isTrue();
        assertThat(turn.toolCalls()).hasSize(1);
        ToolCall call = turn.toolCalls().getFirst();
        assertThat(call.id()).isEqualTo("call_1");
        assertThat(call.name()).isEqualTo("search_jobs");
        assertThat(call.arguments()).contains("Java");

        assertThat(requestBodies).hasSize(1);
        String request = requestBodies.getFirst();
        assertThat(request).contains(
                "\"model\":\"test-model\"",
                "\"tools\":[", "\"tool_choice\":\"auto\"",
                "\"type\":\"function\"", "\"name\":\"search_jobs\"",
                "\"role\":\"system\"", "\"content\":\"system prompt\"");
        assertThat(authorizations.getFirst()).isEqualTo("Bearer sk-test-key");
    }

    @Test
    void omitsToolsOnFinalRoundAndSendsToolResultsAndAssistantCalls() {
        responseBody = """
                {"choices":[{"message":{"role":"assistant","content":"Có 1 job phù hợp."}}]}
                """;
        List<ToolMessage> messages = List.of(
                ToolMessage.of("user", "Tìm job Java"),
                ToolMessage.assistantToolCalls(null, List.of(
                        new ToolCall("call_1", "search_jobs", "{\"query\":\"Java\"}"))),
                ToolMessage.toolResult("call_1", "search_jobs", "{\"total\":1}"));

        ToolTurn turn = provider.completeWithTools("system prompt", messages, List.of());

        assertThat(turn.content()).isEqualTo("Có 1 job phù hợp.");
        assertThat(turn.hasToolCalls()).isFalse();
        String request = requestBodies.getFirst();
        assertThat(request)
                .doesNotContain("\"tools\"", "\"tool_choice\"")
                .contains("\"tool_calls\":[", "\"tool_call_id\":\"call_1\"",
                        "\"role\":\"tool\"", "\"name\":\"search_jobs\"",
                        "\"content\":\"{\\\"total\\\":1}\"",
                        "\"content\":\"\"");
        assertThat(request).contains("\"function\":{\"name\":\"search_jobs\",\"arguments\":\"{\\\"query\\\":\\\"Java\\\"}\"}")
                .as("assistant tool call phải giữ arguments dạng string");
    }

    @Test
    void acceptsObjectArgumentsFromCompatibleProviders() {
        responseBody = """
                {"choices":[{"message":{"role":"assistant","content":"",
                  "tool_calls":[{"id":"call_obj","type":"function",
                    "function":{"name":"search_jobs","arguments":{"query":"React"}}}]}}]}
                """;

        ToolTurn turn = provider.completeWithTools(
                "sys", List.of(ToolMessage.of("user", "React")), List.of(
                        new ToolSpec("search_jobs", "Search", Map.of("type", "object"))));

        assertThat(turn.content()).isNull();
        assertThat(turn.toolCalls()).hasSize(1);
        assertThat(turn.toolCalls().getFirst().arguments()).contains("React");
    }

    @Test
    void throwsProviderExceptionOnEmptyToolResponse() {
        responseBody = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":null}}]}";

        try {
            provider.completeWithTools(
                    "sys", List.of(ToolMessage.of("user", "hi")), List.of());
            throw new AssertionError("Expected ChatProviderException");
        } catch (ChatProvider.ChatProviderException ex) {
            assertThat(ex.getMessage()).contains("rỗng");
        }
    }
}
