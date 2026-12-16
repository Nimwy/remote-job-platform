package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.exception.ApiException;

class ChatRateLimiterTest {

    @Test
    void allowsUpToLimitThenThrows429() {
        ChatProperties properties = new ChatProperties();
        properties.setRateLimit(2);
        properties.setRateWindowSeconds(60);
        ChatRateLimiter limiter = new ChatRateLimiter(properties);

        limiter.check("client-1");
        limiter.check("client-1");

        assertThatThrownBy(() -> limiter.check("client-1"))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException apiError = (ApiException) error;
                    assertThat(apiError.getStatus()).isEqualTo(429);
                    assertThat(apiError.getCode()).isEqualTo("rate_limit_exceeded");
                });

        // Client khác không bị ảnh hưởng
        limiter.check("client-2");
    }
}
