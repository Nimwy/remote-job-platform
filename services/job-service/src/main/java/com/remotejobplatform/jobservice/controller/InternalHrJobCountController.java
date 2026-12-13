package com.remotejobplatform.jobservice.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.HrJobCountsRequest;
import com.remotejobplatform.jobservice.dto.HrJobCountsResponse;
import com.remotejobplatform.jobservice.security.InternalTokenVerifier;
import com.remotejobplatform.jobservice.service.HrJobCountService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/internal/hr-profiles")
public class InternalHrJobCountController {

    private final HrJobCountService hrJobCountService;
    private final InternalTokenVerifier internalTokenVerifier;

    public InternalHrJobCountController(HrJobCountService hrJobCountService,
                                        InternalTokenVerifier internalTokenVerifier) {
        this.hrJobCountService = hrJobCountService;
        this.internalTokenVerifier = internalTokenVerifier;
    }

    @PostMapping("/job-counts")
    public HrJobCountsResponse counts(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @Valid @RequestBody HrJobCountsRequest request) {
        internalTokenVerifier.requireAuthorized(token);
        return new HrJobCountsResponse(hrJobCountService.counts(request.hrUserIds()));
    }
}
