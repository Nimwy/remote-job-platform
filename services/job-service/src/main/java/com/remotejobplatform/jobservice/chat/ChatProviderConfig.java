package com.remotejobplatform.jobservice.chat;

public record ChatProviderConfig(
        String provider,
        String baseUrl,
        String model,
        String apiKey,
        int timeoutMs
) {
}
