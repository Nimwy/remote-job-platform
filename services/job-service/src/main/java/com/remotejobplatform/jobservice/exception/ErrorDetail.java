package com.remotejobplatform.jobservice.exception;

import java.util.List;

public record ErrorDetail(
        String code,
        String message,
        List<FieldErrorDetail> details
) {
}
