package com.remotejobplatform.authservice.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.dto.AdminUserResponse;
import com.remotejobplatform.authservice.dto.PagedResponse;
import com.remotejobplatform.authservice.security.CurrentUserService;
import com.remotejobplatform.authservice.service.AdminUserService;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;
    private final CurrentUserService currentUserService;

    public AdminUserController(AdminUserService adminUserService,
                               CurrentUserService currentUserService) {
        this.adminUserService = adminUserService;
        this.currentUserService = currentUserService;
    }

    @GetMapping
    public PagedResponse<AdminUserResponse> listHrUsers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return adminUserService.listHrUsers(search, status, page, pageSize);
    }

    @PostMapping("/{userId}/approve")
    public AdminUserResponse approve(@PathVariable Long userId, HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return adminUserService.approve(userId);
    }

    @PostMapping("/{userId}/block")
    public AdminUserResponse block(@PathVariable Long userId, HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return adminUserService.block(userId);
    }

    @PostMapping("/{userId}/unblock")
    public AdminUserResponse unblock(@PathVariable Long userId, HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return adminUserService.unblock(userId);
    }
}
