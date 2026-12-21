package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.StreamingChatProvider.StreamCallbacks;
import com.sun.net.httpserver.HttpServer;

class OpenAiCompatibleChatProviderStreamTest {

    private HttpServer server;
    private OpenAiCompatibleChatProvider provider;
    private final List<String> requestBodies = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();
    private volatile String responseBody;
    private volatile String contentType;
    private volatile int responseStatus;

    @BeforeEach
    void setUp() throws IOException {
        requestBodies.clear();
        authorizations.clear();
        responseStatus = 200;
        contentType = "text/event-stream";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(body);
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().flush();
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
    void streamsContentDeltasAndIgnoresReasoningContent() {
        responseBody = """
                data: {"choices":[{"delta":{"role":"assistant"}}]}

                data: {"choices":[{"delta":{"reasoning_content":"internal thinking"}}]}

                data: {"choices":[{"delta":{"content":"Xin "}}]}

                data: {"choices":[{"delta":{"content":"chào"}}]}

                data: [DONE]

                """;
        List<String> deltas = new ArrayList<>();
        StreamCallbacks callbacks = new StreamCallbacks() {
            @Override
            public void onDelta(String text) {
                deltas.add(text);
            }

            @Override
            public boolean isCancelled() {
                return false;
            }
        };

        String answer = provider.streamComplete(
                "system prompt", List.of(new Message("user", "hi")), callbacks);

        assertThat(answer).isEqualTo("Xin chào");
        assertThat(deltas).containsExactly("Xin ", "chào");
        assertThat(requestBodies).hasSize(1);
        assertThat(requestBodies.getFirst())
                .contains("\"stream\":true", "\"model\":\"test-model\"",
                        "\"role\":\"system\"", "\"content\":\"system prompt\"");
        assertThat(authorizations.getFirst()).isEqualTo("Bearer sk-test-key");
    }

    @Test
    void fallsBackToNonStreamingJsonBodyWhenProviderIgnoresStreamFlag() {
        contentType = "application/json";
        responseBody = """
                {"choices":[{"message":{"role":"assistant","content":"RAG answer"}}]}
                """;
        List<String> deltas = new ArrayList<>();
        StreamCallbacks callbacks = new StreamCallbacks() {
            @Override
            public void onDelta(String text) {
                deltas.add(text);
            }

            @Override
            public boolean isCancelled() {
                return false;
            }
        };

        String answer = provider.streamComplete(
                "sys", List.of(new Message("user", "hi")), callbacks);

        assertThat(answer).isEqualTo("RAG answer");
        assertThat(deltas).containsExactly("RAG answer");
    }

    @Test
    void throwsProviderExceptionOnHttpErrorOrEmptyStream() {
        responseStatus = 500;
        contentType = "application/json";
        responseBody = "{\"error\":\"boom\"}";
        StreamCallbacks callbacks = new StreamCallbacks() {
            @Override
            public void onDelta(String text) {
            }

            @Override
            public boolean isCancelled() {
                return false;
            }
        };
        try {
            provider.streamComplete("sys", List.of(new Message("user", "hi")), callbacks);
            throw new AssertionError("Expected ChatProviderException");
        } catch (ChatProviderException ex) {
            assertThat(ex.getMessage()).contains("HTTP 500");
        }

        responseStatus = 200;
        contentType = "text/event-stream";
        responseBody = "data: [DONE]\n\n";
        try {
            provider.streamComplete("sys", List.of(new Message("user", "hi")), callbacks);
            throw new AssertionError("Expected ChatProviderException");
        } catch (ChatProviderException ex) {
            assertThat(ex.getMessage()).contains("rỗng");
        }
    }

    @Test
    void stopsStreamingWhenCallbacksReportCancelled() {
        responseBody = """
                data: {"choices":[{"delta":{"content":"one"}}]}

                data: {"choices":[{"delta":{"content":"two"}}]}

                data: [DONE]

                """;
        AtomicBoolean cancelled = new AtomicBoolean(false);
        List<String> deltas = new ArrayList<>();
        StreamCallbacks callbacks = new StreamCallbacks() {
            @Override
            public void onDelta(String text) {
                deltas.add(text);
                cancelled.set(true);
            }

            @Override
            public boolean isCancelled() {
                return cancelled.get();
            }
        };
        try {
            provider.streamComplete("sys", List.of(new Message("user", "hi")), callbacks);
            throw new AssertionError("Expected cancellation exception");
        } catch (ChatProviderException ex) {
            assertThat(ex.getMessage()).contains("cancelled");
        }
        assertThat(deltas).containsExactly("one");
    }
}
