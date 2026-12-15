package com.remotejobplatform.jobservice.chat.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank @Size(max = 2000) String message,
        String locale,
        @Size(max = 6) List<@Valid HistoryMessage> history
) {
    public record HistoryMessage(
            @NotBlank @Pattern(regexp = "user|assistant", message = "role phải là user hoặc assistant") String role,
            @NotBlank @Size(max = 2000) String content
    ) {
    }
}
