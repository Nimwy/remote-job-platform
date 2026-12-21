package com.remotejobplatform.jobservice.chat;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.remotejobplatform.jobservice.chat.ChatHistoryService.ChatSession;
import com.remotejobplatform.jobservice.chat.dto.ChatHistoryResponse;
import com.remotejobplatform.jobservice.chat.dto.ChatRequest;
import com.remotejobplatform.jobservice.chat.dto.ChatResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final ChatService chatService;
    private final ChatRateLimiter rateLimiter;
    private final ChatHistoryService historyService;
    private final ChatSessionCookieService cookieService;
    private final ChatProperties properties;
    private final ExecutorService chatStreamExecutor;
    private final ScheduledExecutorService chatStreamScheduler;

    public ChatController(ChatService chatService,
                          ChatRateLimiter rateLimiter,
                          ChatHistoryService historyService,
                          ChatSessionCookieService cookieService,
                          ChatProperties properties,
                          @Qualifier("chatStreamExecutor") ExecutorService chatStreamExecutor,
                          @Qualifier("chatStreamScheduler") ScheduledExecutorService chatStreamScheduler) {
        this.chatService = chatService;
        this.rateLimiter = rateLimiter;
        this.historyService = historyService;
        this.cookieService = cookieService;
        this.properties = properties;
        this.chatStreamExecutor = chatStreamExecutor;
        this.chatStreamScheduler = chatStreamScheduler;
    }

    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request,
                             HttpServletRequest httpRequest,
                             HttpServletResponse httpResponse) {
        rateLimiter.check(clientKey(httpRequest));
        UUID cookieConversationId = cookieService.readConversationId(httpRequest);
        ChatSession session = historyService.resolveSession(cookieConversationId);
        if (session.newConversation()) {
            cookieService.writeConversationCookie(httpResponse, session.conversationId());
        }
        return chatService.chat(request, session);
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody ChatRequest request,
                             HttpServletRequest httpRequest,
                             HttpServletResponse httpResponse) {
        rateLimiter.check(clientKey(httpRequest));
        UUID cookieConversationId = cookieService.readConversationId(httpRequest);
        ChatSession session = historyService.resolveSession(cookieConversationId);
        if (session.newConversation()) {
            cookieService.writeConversationCookie(httpResponse, session.conversationId());
        }
        httpResponse.setCharacterEncoding(java.nio.charset.StandardCharsets.UTF_8.name());
        httpResponse.setHeader("Cache-Control", "no-cache");
        httpResponse.setHeader("X-Accel-Buffering", "no");

        long timeoutMs = Math.max(1000, properties.getStreamTimeoutMs());
        SseEmitter emitter = new SseEmitter(timeoutMs);
        long heartbeatMs = Math.max(0, properties.getStreamHeartbeatMs());
        ChatSseStream sink = new ChatSseStream(emitter, chatStreamScheduler, heartbeatMs);
        chatStreamExecutor.submit(() -> {
            try {
                chatService.streamChat(request, session, sink);
            } catch (RuntimeException ex) {
                log.warn("Chat stream failed: {}", ex.getMessage());
                sink.error("chat_error", "Không thể xử lý câu hỏi lúc này. Vui lòng thử lại.", true);
            }
        });
        return emitter;
    }

    @GetMapping("/history")
    public ChatHistoryResponse history(HttpServletRequest httpRequest) {
        UUID conversationId = cookieService.readConversationId(httpRequest);
        return historyService.loadHistory(conversationId);
    }

    private String clientKey(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
