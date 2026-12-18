package com.remotejobplatform.jobservice.chat.dto;

import java.time.Instant;
import java.util.List;

public record ChatHistoryResponse(
        List<ChatHistoryMessage> messages
) {
    public record ChatHistoryMessage(
            String role,
            String content,
            List<Citation> citations,
            Instant createdAt
    ) {
    }
}
