package com.remotejobplatform.jobservice.chat;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.remotejobplatform.jobservice.chat.dto.ChatResponse;
import com.remotejobplatform.jobservice.chat.dto.Citation;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Bọc SseEmitter: serialize event JSON, heartbeat định kỳ và theo dõi client disconnect. */
public class ChatSseStream implements ChatStreamSink {

    private static final Logger log = LoggerFactory.getLogger(ChatSseStream.class);

    private final SseEmitter emitter;
    private final ScheduledExecutorService scheduler;
    private final long heartbeatMs;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final Object sendLock = new Object();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ScheduledFuture<?> heartbeat;

    public ChatSseStream(SseEmitter emitter,
                         ScheduledExecutorService scheduler,
                         long heartbeatMs) {
        this.emitter = emitter;
        this.scheduler = scheduler;
        this.heartbeatMs = heartbeatMs;
        emitter.onCompletion(() -> {
            cancelled.set(true);
            stopHeartbeat();
        });
        emitter.onTimeout(() -> {
            cancelled.set(true);
            stopHeartbeat();
            completeQuietly();
        });
        emitter.onError(ex -> {
            cancelled.set(true);
            stopHeartbeat();
        });
        if (scheduler != null && heartbeatMs > 0) {
            this.heartbeat = scheduler.scheduleAtFixedRate(
                    this::sendHeartbeat, heartbeatMs, heartbeatMs, TimeUnit.MILLISECONDS);
        } else {
            this.heartbeat = null;
        }
    }

    @Override
    public void meta(String conversationId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("conversation_id", conversationId);
        send("meta", payload);
    }

    @Override
    public void status(String stage) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("stage", stage);
        send("status", payload);
    }

    @Override
    public void delta(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("text", text);
        send("delta", payload);
    }

    @Override
    public void replace(String answer, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("answer", answer == null ? "" : answer);
        payload.put("reason", reason);
        send("replace", payload);
    }

    @Override
    public void done(ChatResponse response, String mode) {
        List<Citation> citations = response == null || response.citations() == null
                ? List.of()
                : response.citations();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("answer", response == null ? "" : response.answer());
        payload.put("citations", citations);
        payload.put("degraded", response != null && response.degraded());
        payload.put("conversation_id", response == null ? null : response.conversationId());
        payload.put("mode", mode);
        send("done", payload);
        finish();
    }

    @Override
    public void error(String code, String message, boolean retryable) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        payload.put("retryable", retryable);
        send("error", payload);
        finish();
    }

    @Override
    public boolean isCancelled() {
        return cancelled.get();
    }

    private void send(String name, Map<String, Object> payload) {
        if (closed.get() || cancelled.get()) {
            return;
        }
        final String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (RuntimeException ex) {
            log.warn("Cannot serialize SSE payload event={}: {}", name, ex.getMessage());
            return;
        }
        synchronized (sendLock) {
            if (closed.get() || cancelled.get()) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().name(name).data(json));
            } catch (IOException | RuntimeException ex) {
                cancelled.set(true);
                stopHeartbeat();
                log.debug("Chat SSE client disconnected: {}", ex.getMessage());
            }
        }
    }

    private void sendHeartbeat() {
        if (closed.get() || cancelled.get()) {
            return;
        }
        synchronized (sendLock) {
            if (closed.get() || cancelled.get()) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (IOException | RuntimeException ex) {
                cancelled.set(true);
                stopHeartbeat();
            }
        }
    }

    private void finish() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        stopHeartbeat();
        completeQuietly();
    }

    private void completeQuietly() {
        try {
            emitter.complete();
        } catch (RuntimeException ex) {
            log.debug("Cannot complete SSE emitter: {}", ex.getMessage());
        }
    }

    private void stopHeartbeat() {
        if (heartbeat != null && !heartbeat.isCancelled()) {
            heartbeat.cancel(false);
        }
    }
}
