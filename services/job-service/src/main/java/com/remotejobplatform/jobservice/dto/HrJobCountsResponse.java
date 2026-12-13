package com.remotejobplatform.jobservice.dto;

import java.util.Map;

public record HrJobCountsResponse(
        Map<Long, Long> counts
) {
}
