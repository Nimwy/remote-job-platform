package com.remotejobplatform.jobservice.dto;

public record HrStatsResponse(
        long total,
        long draft,
        long pending,
        long approved,
        long rejected,
        long closed,
        long hidden,
        long expired
) {
}
