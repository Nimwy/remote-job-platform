package com.remotejobplatform.jobservice.controller;

import java.util.UUID;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.chat.AdminChatHistoryService;
import com.remotejobplatform.jobservice.chat.dto.AdminChatConversationDetailResponse;
import com.remotejobplatform.jobservice.chat.dto.AdminChatConversationSummaryResponse;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.security.CurrentUserResolver;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/admin/chat-conversations")
public class AdminChatHistoryController {

    private final AdminChatHistoryService adminChatHistoryService;
    private final CurrentUserResolver currentUserResolver;

    public AdminChatHistoryController(AdminChatHistoryService adminChatHistoryService,
                                      CurrentUserResolver currentUserResolver) {
        this.adminChatHistoryService = adminChatHistoryService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public PageResponse<AdminChatConversationSummaryResponse> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String model,
            @RequestParam(name = "prompt_profile", required = false) String promptProfile,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) Boolean degraded,
            @RequestParam(name = "has_tools", required = false) Boolean hasTools,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminChatHistoryService.list(
                q, provider, model, promptProfile, mode, degraded, hasTools, from, to, page, pageSize);
    }

    @GetMapping("/{conversationId}")
    public AdminChatConversationDetailResponse detail(@PathVariable UUID conversationId,
                                                      HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminChatHistoryService.detail(conversationId);
    }

    @DeleteMapping("/{conversationId}")
    public void delete(@PathVariable UUID conversationId, HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        adminChatHistoryService.delete(conversationId);
    }
}
