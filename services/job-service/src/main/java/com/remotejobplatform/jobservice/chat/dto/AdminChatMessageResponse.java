package com.remotejobplatform.jobservice.chat.dto;

import java.time.Instant;
import java.util.List;

import tools.jackson.databind.JsonNode;

public record AdminChatMessageResponse(
        Long id,
        String role,
        String content,
        List<Citation> citations,
        String provider,
        String model,
        String promptProfile,
        String locale,
        String mode,
        boolean degraded,
        Integer latencyMs,
        String systemPrompt,
        JsonNode toolTrace,
        JsonNode requestMeta,
        Instant createdAt
) {
}
