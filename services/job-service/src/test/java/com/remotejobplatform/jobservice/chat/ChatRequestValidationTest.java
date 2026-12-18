package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.chat.dto.ChatRequest;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

class ChatRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsNormalRequest() {
        ChatRequest request = new ChatRequest("Xin chào", "vi");
        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsBlankMessage() {
        ChatRequest request = new ChatRequest("   ", "vi");
        assertThat(validator.validate(request))
                .anyMatch(violation -> violation.getPropertyPath().toString().equals("message"));
    }

    @Test
    void rejectsTooLongMessage() {
        ChatRequest request = new ChatRequest("x".repeat(2001), "vi");
        assertThat(validator.validate(request))
                .anyMatch(violation -> violation.getPropertyPath().toString().equals("message"));
    }
}
