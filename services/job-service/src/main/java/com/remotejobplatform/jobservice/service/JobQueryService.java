package com.remotejobplatform.jobservice.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.JobListItemResponse;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.exception.InvalidRequestException;
import com.remotejobplatform.jobservice.mapper.JobMapper;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.JobSpecifications;

@Service
public class JobQueryService {

    private final JobRepository jobRepository;
    private final JobMapper jobMapper;
    private final CompanyService companyService;

    public JobQueryService(JobRepository jobRepository,
                           JobMapper jobMapper,
                           CompanyService companyService) {
        this.jobRepository = jobRepository;
        this.jobMapper = jobMapper;
        this.companyService = companyService;
    }

    @Transactional(readOnly = true)
    public PageResponse<JobListItemResponse> searchPublicJobs(JobSearchCriteria criteria, int page, int pageSize) {
        Pageable pageable = PageRequest.of(page - 1, pageSize, resolveSort(criteria.sort()));
        Page<Job> result = jobRepository.findAll(
                Specification.allOf(buildSpecifications(criteria)), pageable);
        return PageResponse.from(result.map(jobMapper::toListItem));
    }

    @Transactional(readOnly = true)
    public long countPublicJobs(JobSearchCriteria criteria) {
        return jobRepository.count(Specification.allOf(buildSpecifications(criteria)));
    }

    private List<Specification<Job>> buildSpecifications(JobSearchCriteria criteria) {
        List<Specification<Job>> specifications = new ArrayList<>();
        specifications.add(JobSpecifications.publiclyVisible(Instant.now()));

        if (criteria.keywords() != null && !criteria.keywords().isEmpty()) {
            specifications.add(JobSpecifications.keywordAny(criteria.keywords()));
        } else if (hasText(criteria.q())) {
            specifications.add(JobSpecifications.keyword(criteria.q().trim()));
        }
        if (hasText(criteria.category())) {
            specifications.add(JobSpecifications.categorySlug(criteria.category().trim()));
        }
        if (criteria.tags() != null && !criteria.tags().isEmpty()) {
            specifications.add(JobSpecifications.tagSlugs(criteria.tags()));
        }
        if (hasText(criteria.jobType())) {
            specifications.add(JobSpecifications.jobType(criteria.jobType().trim()));
        }
        if (criteria.salaryMin() != null) {
            specifications.add(JobSpecifications.salaryMin(criteria.salaryMin()));
        }
        if (criteria.salaryMax() != null) {
            specifications.add(JobSpecifications.salaryMax(criteria.salaryMax()));
        }
        if (criteria.salaryRequired()) {
            specifications.add(JobSpecifications.hasSalary());
        }
        if (hasText(criteria.currency())) {
            specifications.add(JobSpecifications.currency(criteria.currency().trim()));
        }
        if (hasText(criteria.location())) {
            specifications.add(JobSpecifications.locationContains(criteria.location().trim()));
        }
        if (hasText(criteria.timezone())) {
            specifications.add(JobSpecifications.timezone(criteria.timezone().trim()));
        }
        if (hasText(criteria.companySlug())) {
            String companySlug = criteria.companySlug().trim();
            String companyName = companyService.findCompanyNameBySlug(companySlug).orElse(null);
            specifications.add(companyName == null
                    ? JobSpecifications.none()
                    : JobSpecifications.companyNameIgnoreCase(companyName));
        }
        return specifications;
    }

    private Sort resolveSort(String sort) {
        String normalized = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "", "newest" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            case "salary_desc" -> Sort.by(
                    Sort.Order.desc("salaryMax").nullsLast(),
                    Sort.Order.desc("salaryMin").nullsLast(),
                    Sort.Order.desc("createdAt"),
                    Sort.Order.desc("id")
            );
            case "salary_asc" -> Sort.by(
                    Sort.Order.asc("salaryMin").nullsLast(),
                    Sort.Order.asc("salaryMax").nullsLast(),
                    Sort.Order.desc("createdAt"),
                    Sort.Order.desc("id")
            );
            default -> throw new InvalidRequestException(
                    "sort", "must be one of newest, salary_desc, salary_asc");
        };
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
