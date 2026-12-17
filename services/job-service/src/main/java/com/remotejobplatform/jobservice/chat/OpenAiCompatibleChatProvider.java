package com.remotejobplatform.jobservice.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonProperty;

public class OpenAiCompatibleChatProvider implements ChatProvider {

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
        return execute(payload);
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
        return execute(payload);
    }

    private String execute(ChatCompletionRequest payload) {
        try {
            RestClient.RequestBodySpec request = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON);
            if (config.apiKey() != null && !config.apiKey().isBlank()) {
                request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey());
            }

            ChatCompletionResponse response = request
                    .body(payload)
                    .retrieve()
                    .body(ChatCompletionResponse.class);

            if (response == null || response.choices() == null || response.choices().isEmpty()) {
                throw new ChatProviderException("LLM không trả về nội dung");
            }
            MessagePayload answer = response.choices().getFirst().message();
            if (answer == null || answer.content() == null || answer.content().isBlank()) {
                throw new ChatProviderException("LLM trả về câu trả lời rỗng");
            }
            return answer.content().trim();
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

    public record MessagePayload(String role, String content) {
    }

    public record ChatCompletionResponse(List<Choice> choices) {
    }

    public record Choice(MessagePayload message) {
    }
}
