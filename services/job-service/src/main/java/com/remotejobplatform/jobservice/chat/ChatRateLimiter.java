package com.remotejobplatform.jobservice.chat;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import com.remotejobplatform.jobservice.exception.ApiException;

@Component
public class ChatRateLimiter {

    private final ChatProperties properties;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public ChatRateLimiter(ChatProperties properties) {
        this.properties = properties;
    }

    public void check(String key) {
        long now = System.currentTimeMillis();
        long windowMs = Math.max(1, properties.getRateWindowSeconds()) * 1000L;
        Window window = windows.compute(key, (ignored, existing) -> {
            if (existing == null || now - existing.startMs() >= windowMs) {
                return new Window(now, 1);
            }
            return new Window(existing.startMs(), existing.count() + 1);
        });
        if (windows.size() > 2000) {
            windows.entrySet().removeIf(entry -> now - entry.getValue().startMs() >= windowMs);
        }
        if (window.count() > Math.max(1, properties.getRateLimit())) {
            throw new ApiException(429, "rate_limit_exceeded",
                    "Bạn hỏi quá nhanh, vui lòng thử lại sau ít phút");
        }
    }

    private record Window(long startMs, int count) {
    }
}
