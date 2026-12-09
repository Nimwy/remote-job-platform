package com.remotejobplatform.authservice.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.dto.AdminActionResult;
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
    public ResponseEntity<AdminUserResponse> approve(@PathVariable Long userId, HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return toResponse(adminUserService.approve(userId));
    }

    @PostMapping("/{userId}/block")
    public ResponseEntity<AdminUserResponse> block(@PathVariable Long userId, HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return toResponse(adminUserService.block(userId));
    }

    @PostMapping("/{userId}/unblock")
    public ResponseEntity<AdminUserResponse> unblock(@PathVariable Long userId, HttpServletRequest request) {
        currentUserService.requireAdmin(request);
        return toResponse(adminUserService.unblock(userId));
    }

    /**
     * 202 = projection chưa được Job Service xác nhận, còn retry.
     * 200 = không cần sync (idempotent) hoặc đã xong ngay.
     */
    private ResponseEntity<AdminUserResponse> toResponse(AdminActionResult result) {
        HttpStatus status = result.syncPending() ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.user());
    }
}
