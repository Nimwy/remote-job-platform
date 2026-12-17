package com.remotejobplatform.jobservice.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChatSettingsRequest(
        @NotBlank
        @Size(max = 20)
        @Pattern(regexp = "ollama|openai|deepseek|gemini|custom",
                message = "provider phải là ollama, openai, deepseek, gemini hoặc custom")
        String provider,

        @NotBlank
        @Size(max = 500)
        String baseUrl,

        @NotBlank
        @Size(max = 200)
        String model,

        @Size(max = 1000)
        String apiKey,

        Boolean enabled,

        Boolean toolCallingEnabled
) {
}
