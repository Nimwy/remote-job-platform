package com.remotejobplatform.jobservice.dto;

import jakarta.validation.constraints.NotBlank;

public record RejectRequest(
        @NotBlank String reason
) {
}
