package com.remotejobplatform.jobservice.dto;

import java.util.List;

public record HrProfileSyncRequest(
        Long profileVersion,
        String companyName,
        String accountStatus,
        List<HrContactSnapshot> contacts
) {
}
