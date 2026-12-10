package com.remotejobplatform.jobservice.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.HrJobResponse;
import com.remotejobplatform.jobservice.dto.HrStatsResponse;
import com.remotejobplatform.jobservice.dto.JobCreateRequest;
import com.remotejobplatform.jobservice.dto.JobUpdateRequest;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.security.CurrentUserResolver;
import com.remotejobplatform.jobservice.service.HrJobService;
import com.remotejobplatform.jobservice.service.HrJobStatsService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/hr/jobs")
public class HrJobController {

    private final HrJobService hrJobService;
    private final HrJobStatsService hrJobStatsService;
    private final CurrentUserResolver currentUserResolver;

    public HrJobController(HrJobService hrJobService,
                           HrJobStatsService hrJobStatsService,
                           CurrentUserResolver currentUserResolver) {
        this.hrJobService = hrJobService;
        this.hrJobStatsService = hrJobStatsService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public PageResponse<HrJobResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
            HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return hrJobService.list(hrUserId, status, page, pageSize);
    }

    @GetMapping("/stats")
    public HrStatsResponse stats(HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return hrJobStatsService.stats(hrUserId);
    }

    @GetMapping("/{jobId}")
    public HrJobResponse get(@PathVariable Long jobId, HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return hrJobService.get(hrUserId, jobId);
    }

    @PostMapping
    public ResponseEntity<HrJobResponse> create(@Valid @RequestBody JobCreateRequest payload,
                                                HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return ResponseEntity.status(HttpStatus.CREATED).body(hrJobService.create(hrUserId, payload));
    }

    @PatchMapping("/{jobId}")
    public HrJobResponse update(@PathVariable Long jobId,
                                @RequestBody JobUpdateRequest payload,
                                HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return hrJobService.update(hrUserId, jobId, payload);
    }

    @PostMapping("/{jobId}/submit")
    public HrJobResponse submit(@PathVariable Long jobId, HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return hrJobService.submit(hrUserId, jobId);
    }

    @PostMapping("/{jobId}/close")
    public HrJobResponse close(@PathVariable Long jobId, HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        return hrJobService.close(hrUserId, jobId);
    }

    @DeleteMapping("/{jobId}")
    public ResponseEntity<Void> delete(@PathVariable Long jobId, HttpServletRequest request) {
        Long hrUserId = currentUserResolver.requireHr(request).userId();
        hrJobService.delete(hrUserId, jobId);
        return ResponseEntity.noContent().build();
    }
}
