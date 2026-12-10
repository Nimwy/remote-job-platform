package com.remotejobplatform.authservice.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.remotejobplatform.authservice.security.RateLimiter;

@Configuration
public class RateLimitConfig {

    @Bean
    public RateLimiter loginRateLimiter(
            @Value("${app.rate-limit.login.limit:10}") int limit,
            @Value("${app.rate-limit.login.window-seconds:60}") long windowSeconds) {
        return new RateLimiter(limit, Duration.ofSeconds(windowSeconds));
    }

    @Bean
    public RateLimiter registerRateLimiter(
            @Value("${app.rate-limit.register.limit:10}") int limit,
            @Value("${app.rate-limit.register.window-seconds:3600}") long windowSeconds) {
        return new RateLimiter(limit, Duration.ofSeconds(windowSeconds));
    }

    @Bean
    public RateLimiter refreshRateLimiter(
            @Value("${app.rate-limit.refresh.limit:30}") int limit,
            @Value("${app.rate-limit.refresh.window-seconds:60}") long windowSeconds) {
        return new RateLimiter(limit, Duration.ofSeconds(windowSeconds));
    }

    @Bean
    public RateLimiter passwordRateLimiter(
            @Value("${app.rate-limit.password.limit:5}") int limit,
            @Value("${app.rate-limit.password.window-seconds:300}") long windowSeconds) {
        return new RateLimiter(limit, Duration.ofSeconds(windowSeconds));
    }
}
