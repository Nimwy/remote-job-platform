package com.remotejobplatform.jobservice.chat;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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

    private final ChatService chatService;
    private final ChatRateLimiter rateLimiter;
    private final ChatHistoryService historyService;
    private final ChatSessionCookieService cookieService;

    public ChatController(ChatService chatService,
                          ChatRateLimiter rateLimiter,
                          ChatHistoryService historyService,
                          ChatSessionCookieService cookieService) {
        this.chatService = chatService;
        this.rateLimiter = rateLimiter;
        this.historyService = historyService;
        this.cookieService = cookieService;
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
