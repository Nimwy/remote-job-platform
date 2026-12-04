package com.remotejobplatform.jobservice.dto;

public record HrProfileSyncResponse(
        Long hrUserId,
        long profileVersion,
        String result
) {
}
