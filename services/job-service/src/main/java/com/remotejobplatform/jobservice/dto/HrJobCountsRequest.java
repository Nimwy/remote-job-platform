package com.remotejobplatform.jobservice.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record HrJobCountsRequest(
        @NotNull @Size(max = 100) List<Long> hrUserIds
) {
}
