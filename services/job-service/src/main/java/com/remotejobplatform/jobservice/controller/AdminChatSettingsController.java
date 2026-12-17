package com.remotejobplatform.jobservice.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.chat.ChatSettingsService;
import com.remotejobplatform.jobservice.chat.dto.ChatSettingsRequest;
import com.remotejobplatform.jobservice.chat.dto.ChatSettingsResponse;
import com.remotejobplatform.jobservice.chat.dto.ChatSettingsTestResponse;
import com.remotejobplatform.jobservice.security.AuthenticatedUser;
import com.remotejobplatform.jobservice.security.CurrentUserResolver;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/admin/chat-settings")
public class AdminChatSettingsController {

    private final ChatSettingsService chatSettingsService;
    private final CurrentUserResolver currentUserResolver;

    public AdminChatSettingsController(ChatSettingsService chatSettingsService,
                                       CurrentUserResolver currentUserResolver) {
        this.chatSettingsService = chatSettingsService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public ChatSettingsResponse get(HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return chatSettingsService.getForAdmin();
    }

    @PostMapping("/test")
    public ChatSettingsTestResponse test(@Valid @RequestBody ChatSettingsRequest payload,
                                         HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return chatSettingsService.test(payload);
    }

    @PutMapping
    public ChatSettingsResponse update(@Valid @RequestBody ChatSettingsRequest payload,
                                       HttpServletRequest request) {
        AuthenticatedUser admin = currentUserResolver.requireAdmin(request);
        return chatSettingsService.save(payload, admin.userId());
    }

    @DeleteMapping
    public ChatSettingsResponse reset(HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return chatSettingsService.reset();
    }
}
