package com.remotejobplatform.jobservice.chat.dto;

import java.util.List;

public record ChatResponse(
        String answer,
        List<Citation> citations,
        boolean degraded,
        String conversationId
) {
    public ChatResponse(String answer, List<Citation> citations, boolean degraded) {
        this(answer, citations, degraded, null);
    }
}
