package com.remotejobplatform.jobservice.service;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.JobDetailResponse;
import com.remotejobplatform.jobservice.dto.JobListItemResponse;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.mapper.JobMapper;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.JobSpecifications;

/**
 * Query job public dùng chung cho trang công ty và chatbot/AI.
 * Chỉ đọc; không tăng views và không lộ dữ liệu HR/Admin private.
 */
@Service
public class PublicJobQueryService {

    private final JobQueryService jobQueryService;
    private final JobRepository jobRepository;
    private final JobMapper jobMapper;

    public PublicJobQueryService(JobQueryService jobQueryService,
                                 JobRepository jobRepository,
                                 JobMapper jobMapper) {
        this.jobQueryService = jobQueryService;
        this.jobRepository = jobRepository;
        this.jobMapper = jobMapper;
    }

    public PageResponse<JobListItemResponse> search(JobSearchCriteria criteria, int page, int pageSize) {
        return jobQueryService.searchPublicJobs(criteria, page, pageSize);
    }

    public long count(JobSearchCriteria criteria) {
        return jobQueryService.countPublicJobs(criteria);
    }

    @Transactional(readOnly = true)
    public Optional<JobDetailResponse> findPublicDetailById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return jobRepository.findOne(Specification.allOf(
                        JobSpecifications.publiclyVisible(Instant.now()),
                        JobSpecifications.id(id)))
                .map(jobMapper::toDetail);
    }

    @Transactional(readOnly = true)
    public Optional<JobDetailResponse> findPublicDetailBySlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return Optional.empty();
        }
        return jobRepository.findOne(Specification.allOf(
                        JobSpecifications.publiclyVisible(Instant.now()),
                        JobSpecifications.slug(slug.trim())))
                .map(jobMapper::toDetail);
    }

    @Transactional(readOnly = true)
    public Optional<JobDetailResponse> findPublicDetail(String idOrSlug) {
        if (idOrSlug == null || idOrSlug.isBlank()) {
            return Optional.empty();
        }
        String value = idOrSlug.trim();
        if (value.chars().allMatch(Character::isDigit)) {
            try {
                return findPublicDetailById(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                // quá lớn để là id hợp lệ -> coi như slug
            }
        }
        return findPublicDetailBySlug(value);
    }
}
