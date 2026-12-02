package com.remotejobplatform.jobservice.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
import com.remotejobplatform.jobservice.mapper.JobMapper;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.JobSpecifications;

@Service
public class JobQueryService {

    private final JobRepository jobRepository;
    private final JobMapper jobMapper;

    public JobQueryService(JobRepository jobRepository, JobMapper jobMapper) {
        this.jobRepository = jobRepository;
        this.jobMapper = jobMapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<JobListItemResponse> searchPublicJobs(JobSearchCriteria criteria, int page, int pageSize) {
        List<Specification<Job>> specifications = new ArrayList<>();
        specifications.add(JobSpecifications.publiclyVisible(Instant.now()));

        if (hasText(criteria.q())) {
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
        if (hasText(criteria.location())) {
            specifications.add(JobSpecifications.locationContains(criteria.location().trim()));
        }
        if (hasText(criteria.timezone())) {
            specifications.add(JobSpecifications.timezone(criteria.timezone().trim()));
        }

        Pageable pageable = PageRequest.of(
                page - 1,
                pageSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Page<Job> result = jobRepository.findAll(Specification.allOf(specifications), pageable);
        return PageResponse.from(result.map(jobMapper::toListItem));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
