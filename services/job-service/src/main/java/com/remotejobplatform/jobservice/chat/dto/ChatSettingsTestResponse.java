package com.remotejobplatform.jobservice.chat.dto;

public record ChatSettingsTestResponse(
        boolean ok,
        long latencyMs,
        String message
) {
}
