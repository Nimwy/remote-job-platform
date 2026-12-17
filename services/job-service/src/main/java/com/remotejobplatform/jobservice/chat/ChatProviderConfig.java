package com.remotejobplatform.jobservice.chat;

public record ChatProviderConfig(
        String provider,
        String baseUrl,
        String model,
        String apiKey,
        int timeoutMs,
        boolean toolCallingEnabled
) {

    public ChatProviderConfig(String provider,
                              String baseUrl,
                              String model,
                              String apiKey,
                              int timeoutMs) {
        this(provider, baseUrl, model, apiKey, timeoutMs, true);
    }
}
