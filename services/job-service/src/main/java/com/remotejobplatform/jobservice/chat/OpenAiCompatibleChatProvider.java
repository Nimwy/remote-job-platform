package com.remotejobplatform.jobservice.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonProperty;

@Component
@ConditionalOnProperty(name = "app.chat.enabled", havingValue = "true")
public class OpenAiCompatibleChatProvider implements ChatProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleChatProvider.class);
    private static final int MAX_TOKENS = 700;

    private final ChatProperties properties;
    private final RestClient restClient;

    public OpenAiCompatibleChatProvider(ChatProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getTimeoutMs()));
        this.restClient = RestClient.builder()
                .baseUrl(trimTrailingSlash(properties.getBaseUrl()))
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
                properties.getModel(),
                messages,
                false,
                0.2,
                MAX_TOKENS
        );

        try {
            RestClient.RequestBodySpec request = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON);
            if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
                request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey());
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
