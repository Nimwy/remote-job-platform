package com.remotejobplatform.jobservice.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.HrProfileSyncRequest;
import com.remotejobplatform.jobservice.dto.HrProfileSyncResponse;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.service.HrProfileSyncService;

@RestController
@RequestMapping("/internal/hr-profiles")
public class InternalHrProfileController {

    private final HrProfileSyncService hrProfileSyncService;
    private final String internalToken;

    public InternalHrProfileController(HrProfileSyncService hrProfileSyncService,
                                       @Value("${app.internal-token:}") String internalToken) {
        this.hrProfileSyncService = hrProfileSyncService;
        this.internalToken = internalToken;
    }

    @PutMapping("/{hrUserId}")
    public HrProfileSyncResponse sync(@PathVariable Long hrUserId,
                                      @RequestHeader(value = "X-Internal-Token", required = false) String token,
                                      @RequestBody HrProfileSyncRequest request) {
        if (!isAuthorized(token)) {
            throw new ApiException(401, "internal.unauthorized", "Unauthorized");
        }
        return hrProfileSyncService.sync(hrUserId, request);
    }

    /**
     * So sánh constant-time để không rò rỉ thông tin qua thời gian phản hồi.
     * Token rỗng ở cấu hình thì luôn từ chối.
     */
    private boolean isAuthorized(String token) {
        if (internalToken == null || internalToken.isBlank() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(
                internalToken.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
