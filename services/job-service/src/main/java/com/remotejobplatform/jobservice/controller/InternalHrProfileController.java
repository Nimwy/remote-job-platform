package com.remotejobplatform.jobservice.controller;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.HrProfileSyncRequest;
import com.remotejobplatform.jobservice.dto.HrProfileSyncResponse;
import com.remotejobplatform.jobservice.security.InternalTokenVerifier;
import com.remotejobplatform.jobservice.service.HrProfileSyncService;

@RestController
@RequestMapping("/internal/hr-profiles")
public class InternalHrProfileController {

    private final HrProfileSyncService hrProfileSyncService;
    private final InternalTokenVerifier internalTokenVerifier;

    public InternalHrProfileController(HrProfileSyncService hrProfileSyncService,
                                       InternalTokenVerifier internalTokenVerifier) {
        this.hrProfileSyncService = hrProfileSyncService;
        this.internalTokenVerifier = internalTokenVerifier;
    }

    @PutMapping("/{hrUserId}")
    public HrProfileSyncResponse sync(@PathVariable Long hrUserId,
                                      @RequestHeader(value = "X-Internal-Token", required = false) String token,
                                      @RequestBody HrProfileSyncRequest request) {
        internalTokenVerifier.requireAuthorized(token);
        return hrProfileSyncService.sync(hrUserId, request);
    }
}
