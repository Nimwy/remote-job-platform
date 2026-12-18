package com.remotejobplatform.jobservice.chat.dto;

import java.time.Instant;

public record AdminChatConversationSummaryResponse(
        String id,
        Instant createdAt,
        Instant updatedAt,
        Instant closedAt,
        String locale,
        String provider,
        String model,
        String promptProfile,
        int messageCount,
        String lastMode,
        boolean lastDegraded,
        boolean hasDegraded,
        boolean hasTools,
        String firstMessage,
        String lastMessage
) {
}
