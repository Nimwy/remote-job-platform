package com.remotejobplatform.jobservice.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

public class OpenAiCompatibleChatProvider implements ChatProvider, ToolCallingChatProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleChatProvider.class);
    private static final int MAX_TOKENS = 700;
    private static final int DEFAULT_TIMEOUT_MS = 60_000;

    private final ChatProviderConfig config;
    private final RestClient restClient;

    public OpenAiCompatibleChatProvider(ChatProviderConfig config) {
        this.config = config;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMs = config.timeoutMs() > 0 ? config.timeoutMs() : DEFAULT_TIMEOUT_MS;
        requestFactory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.restClient = RestClient.builder()
                .baseUrl(trimTrailingSlash(config.baseUrl()))
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public String complete(String systemPrompt, List<Message> history) {
        List<MessagePayload> messages = new ArrayList<>();
        messages.add(new MessagePayload("system", systemPrompt));
        for (Message message : history) {
            messages.add(new MessagePayload(message.role(), message.content()));
        }
        ChatCompletionRequest payload = new ChatCompletionRequest(
                config.model(),
                messages,
                false,
                0.2,
                MAX_TOKENS
        );
        ChatCompletionResponse response = callProvider(payload, ChatCompletionResponse.class);
        if (response == null || response.choices() == null || response.choices().isEmpty()) {
            throw new ChatProviderException("LLM không trả về nội dung");
        }
        MessagePayload answer = response.choices().getFirst().message();
        if (answer == null || answer.content() == null || answer.content().isBlank()) {
            throw new ChatProviderException("LLM trả về câu trả lời rỗng");
        }
        return answer.content().trim();
    }

    @Override
    public ToolTurn completeWithTools(String systemPrompt,
                                      List<ToolMessage> messages,
                                      List<ToolSpec> tools) {
        List<ToolMessagePayload> payloadMessages = new ArrayList<>();
        payloadMessages.add(new ToolMessagePayload("system", systemPrompt, null, null, null));
        for (ToolMessage message : messages) {
            List<ToolCallPayload> toolCalls = null;
            if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
                toolCalls = message.toolCalls().stream()
                        .map(call -> new ToolCallPayload(
                                call.id(),
                                "function",
                                new FunctionPayload(call.name(), call.arguments())))
                        .toList();
            }
            String content = message.content();
            if (content == null && toolCalls != null) {
                content = "";
            }
            payloadMessages.add(new ToolMessagePayload(
                    message.role(),
                    content,
                    toolCalls,
                    message.toolCallId(),
                    message.name()
            ));
        }
        boolean hasTools = tools != null && !tools.isEmpty();
        List<ToolDefinitionPayload> toolPayloads = hasTools
                ? tools.stream()
                        .map(tool -> new ToolDefinitionPayload(
                                "function",
                                new ToolFunctionPayload(tool.name(), tool.description(), tool.parameters())))
                        .toList()
                : null;
        ToolCompletionRequest payload = new ToolCompletionRequest(
                config.model(),
                payloadMessages,
                false,
                0.2,
                MAX_TOKENS,
                toolPayloads,
                hasTools ? "auto" : null
        );
        ToolCompletionResponse response = callProvider(payload, ToolCompletionResponse.class);
        if (response == null || response.choices() == null || response.choices().isEmpty()) {
            throw new ChatProviderException("LLM không trả về nội dung");
        }
        ToolResponseMessage message = response.choices().getFirst().message();
        if (message == null) {
            throw new ChatProviderException("LLM trả về câu trả lời rỗng");
        }
        String content = message.content() == null || message.content().isBlank()
                ? null
                : message.content().trim();
        List<ToolCall> toolCalls = new ArrayList<>();
        if (message.toolCalls() != null) {
            int index = 0;
            for (ToolCallResponse call : message.toolCalls()) {
                if (call == null || call.function() == null
                        || call.function().name() == null || call.function().name().isBlank()) {
                    continue;
                }
                index++;
                String id = call.id() == null || call.id().isBlank()
                        ? "call_" + index
                        : call.id();
                String arguments = normalizeArguments(call.function().arguments());
                toolCalls.add(new ToolCall(id, call.function().name().trim(), arguments));
            }
        }
        if (content == null && toolCalls.isEmpty()) {
            throw new ChatProviderException("LLM trả về câu trả lời rỗng");
        }
        return new ToolTurn(content, toolCalls);
    }

    /** Gọi thử model bằng prompt rất ngắn để kiểm tra base URL, model và API key. */
    public String ping() {
        List<MessagePayload> messages = List.of(new MessagePayload("user", "Reply with OK."));
        ChatCompletionRequest payload = new ChatCompletionRequest(
                config.model(),
                messages,
                false,
                0.0,
                8
        );
        ChatCompletionResponse response = callProvider(payload, ChatCompletionResponse.class);
        if (response == null || response.choices() == null || response.choices().isEmpty()) {
            throw new ChatProviderException("LLM không trả về nội dung");
        }
        MessagePayload answer = response.choices().getFirst().message();
        if (answer == null || answer.content() == null || answer.content().isBlank()) {
            throw new ChatProviderException("LLM trả về câu trả lời rỗng");
        }
        return answer.content().trim();
    }

    private <T> T callProvider(Object payload, Class<T> responseType) {
        try {
            RestClient.RequestBodySpec request = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON);
            if (config.apiKey() != null && !config.apiKey().isBlank()) {
                request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey());
            }
            return request
                    .body(payload)
                    .retrieve()
                    .body(responseType);
        } catch (RestClientResponseException ex) {
            log.warn("Chat provider rejected status={} body={}",
                    ex.getStatusCode().value(), ex.getResponseBodyAsString());
            throw new ChatProviderException("Chat provider trả lỗi HTTP " + ex.getStatusCode().value(), ex);
        } catch (ChatProviderException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Chat provider unreachable: {}", ex.getMessage());
            throw new ChatProviderException("Không kết nối được tới chat provider", ex);
        }
    }

    private static String normalizeArguments(JsonNode arguments) {
        if (arguments == null || arguments.isNull()) {
            return "{}";
        }
        String text = arguments.isTextual() ? arguments.asText() : arguments.toString();
        return text == null || text.isBlank() ? "{}" : text;
    }

    private static String trimTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public record ChatCompletionRequest(
            String model,
            List<MessagePayload> messages,
            boolean stream,
            double temperature,
            @JsonProperty("max_tokens") int maxTokens
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessagePayload(String role, String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChatCompletionResponse(List<Choice> choices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(MessagePayload message) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ToolCompletionRequest(
            String model,
            List<ToolMessagePayload> messages,
            boolean stream,
            double temperature,
            @JsonProperty("max_tokens") int maxTokens,
            @JsonProperty("tools") List<ToolDefinitionPayload> tools,
            @JsonProperty("tool_choice") String toolChoice
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ToolMessagePayload(
            String role,
            String content,
            @JsonProperty("tool_calls") List<ToolCallPayload> toolCalls,
            @JsonProperty("tool_call_id") String toolCallId,
            String name
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ToolCallPayload(String id, String type, FunctionPayload function) {
    }

    public record FunctionPayload(String name, String arguments) {
    }

    public record ToolDefinitionPayload(String type, ToolFunctionPayload function) {
    }

    public record ToolFunctionPayload(String name, String description, Map<String, Object> parameters) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ToolCompletionResponse(List<ToolChoice> choices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ToolChoice(
            @JsonProperty("finish_reason") String finishReason,
            ToolResponseMessage message
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ToolResponseMessage(
            String role,
            String content,
            @JsonProperty("tool_calls") List<ToolCallResponse> toolCalls
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ToolCallResponse(String id, String type, ToolCallFunctionResponse function) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ToolCallFunctionResponse(String name, JsonNode arguments) {
    }
}
