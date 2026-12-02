package com.remotejobplatform.jobservice.exception;

public record FieldErrorDetail(
        String field,
        String reason
) {
}
