package com.remotejobplatform.jobservice.controller;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.jobservice.dto.JobListItemResponse;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.exception.InvalidRequestException;
import com.remotejobplatform.jobservice.service.JobQueryService;

@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobQueryService jobQueryService;

    public JobController(JobQueryService jobQueryService) {
        this.jobQueryService = jobQueryService;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of(
                "service", "job-service",
                "status", "UP"
        );
    }

    @GetMapping
    public PageResponse<JobListItemResponse> listJobs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String tags,
            @RequestParam(name = "job_type", required = false) String jobType,
            @RequestParam(name = "salary_min", required = false) BigDecimal salaryMin,
            @RequestParam(name = "salary_max", required = false) BigDecimal salaryMax,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String timezone,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(name = "page_size", defaultValue = "20") int pageSize) {

        if (page < 1) {
            throw new InvalidRequestException("page", "must be greater than or equal to 1");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new InvalidRequestException("page_size", "must be between 1 and 100");
        }

        List<String> tagSlugs = tags == null
                ? List.of()
                : Arrays.stream(tags.split(","))
                        .map(String::trim)
                        .filter(value -> !value.isBlank())
                        .toList();

        JobSearchCriteria criteria = new JobSearchCriteria(
                q,
                category,
                tagSlugs,
                jobType,
                salaryMin,
                salaryMax,
                location,
                timezone
        );

        return jobQueryService.searchPublicJobs(criteria, page, pageSize);
    }
}
