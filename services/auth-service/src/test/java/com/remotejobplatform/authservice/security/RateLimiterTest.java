package com.remotejobplatform.authservice.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class RateLimiterTest {

    @Test
    void allowsUpToLimitThenBlocks() {
        RateLimiter limiter = new RateLimiter(3, Duration.ofMinutes(1));

        assertThat(limiter.tryAcquire("ip-1")).isTrue();
        assertThat(limiter.tryAcquire("ip-1")).isTrue();
        assertThat(limiter.tryAcquire("ip-1")).isTrue();
        assertThat(limiter.tryAcquire("ip-1")).isFalse();
    }

    @Test
    void tracksKeysIndependently() {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMinutes(1));

        assertThat(limiter.tryAcquire("a")).isTrue();
        assertThat(limiter.tryAcquire("b")).isTrue();
        assertThat(limiter.tryAcquire("a")).isFalse();
    }

    @Test
    void resetsAfterWindow() throws Exception {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMillis(80));

        assertThat(limiter.tryAcquire("ip-2")).isTrue();
        assertThat(limiter.tryAcquire("ip-2")).isFalse();

        Thread.sleep(150);

        assertThat(limiter.tryAcquire("ip-2")).isTrue();
    }
}
