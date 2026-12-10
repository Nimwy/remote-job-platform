package com.remotejobplatform.jobservice.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.AdminJobResponse;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.dto.RejectRequest;
import com.remotejobplatform.jobservice.security.CurrentUserResolver;
import com.remotejobplatform.jobservice.service.AdminJobService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/admin/jobs")
public class AdminJobController {

    private final AdminJobService adminJobService;
    private final CurrentUserResolver currentUserResolver;

    public AdminJobController(AdminJobService adminJobService,
                              CurrentUserResolver currentUserResolver) {
        this.adminJobService = adminJobService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public PageResponse<AdminJobResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(name = "hr_id", required = false) Long hrUserId,
            @RequestParam(name = "category_id", required = false) Long categoryId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminJobService.list(status, q, hrUserId, categoryId, page, pageSize);
    }

    @GetMapping("/pending")
    public PageResponse<AdminJobResponse> listPending(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminJobService.list("pending", null, null, null, page, pageSize);
    }

    @PostMapping("/{jobId}/approve")
    public AdminJobResponse approve(@PathVariable Long jobId, HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminJobService.approve(jobId);
    }

    @PostMapping("/{jobId}/reject")
    public AdminJobResponse reject(@PathVariable Long jobId,
                                   @Valid @RequestBody RejectRequest payload,
                                   HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminJobService.reject(jobId, payload.reason());
    }

    @PostMapping("/{jobId}/hide")
    public AdminJobResponse hide(@PathVariable Long jobId, HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminJobService.hide(jobId);
    }

    @PostMapping("/{jobId}/unhide")
    public AdminJobResponse unhide(@PathVariable Long jobId, HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        return adminJobService.unhide(jobId);
    }

    @DeleteMapping("/{jobId}")
    public void delete(@PathVariable Long jobId, HttpServletRequest request) {
        currentUserResolver.requireAdmin(request);
        adminJobService.delete(jobId);
    }
}
