package com.remotejobplatform.jobservice.chat.dto;

import java.time.Instant;

public record ChatSettingsResponse(
        String provider,
        String baseUrl,
        String model,
        boolean enabled,
        boolean toolCallingEnabled,
        boolean apiKeyConfigured,
        String apiKeyMasked,
        String source,
        Instant updatedAt
) {
}
