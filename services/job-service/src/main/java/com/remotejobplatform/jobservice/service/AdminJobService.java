package com.remotejobplatform.jobservice.service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.AdminJobResponse;
import com.remotejobplatform.jobservice.dto.CategoryResponse;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobStatus;
import com.remotejobplatform.jobservice.entity.JobTag;
import com.remotejobplatform.jobservice.entity.Tag;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.JobSpecifications;

@Service
public class AdminJobService {

    private final JobRepository jobRepository;

    public AdminJobService(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminJobResponse> list(String status,
                                              String q,
                                              Long hrUserId,
                                              Long categoryId,
                                              int page,
                                              int pageSize) {
        validatePagination(page, pageSize);

        Specification<Job> spec = Specification.allOf();
        if (status != null && !status.isBlank()) {
            spec = spec.and(JobSpecifications.status(parseStatus(status)));
        }
        if (q != null && !q.isBlank()) {
            spec = spec.and(JobSpecifications.keyword(q.trim()));
        }
        if (hrUserId != null) {
            spec = spec.and(JobSpecifications.hrUserId(hrUserId));
        }
        if (categoryId != null) {
            spec = spec.and(JobSpecifications.categoryId(categoryId));
        }

        Pageable pageable = PageRequest.of(
                page - 1,
                pageSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Page<Job> jobs = jobRepository.findAll(spec, pageable);
        return PageResponse.from(jobs.map(this::toResponse));
    }

    @Transactional
    public AdminJobResponse approve(Long jobId) {
        Job job = requireJob(jobId);
        if (job.getStatus() != JobStatus.PENDING) {
            throw new ApiException(400, "job.only_pending_can_approve", "Chỉ job pending mới được duyệt");
        }
        job.setStatus(JobStatus.APPROVED);
        job.setRejectionReason(null);
        return toResponse(job);
    }

    @Transactional
    public AdminJobResponse reject(Long jobId, String reason) {
        Job job = requireJob(jobId);
        if (job.getStatus() != JobStatus.PENDING) {
            throw new ApiException(400, "job.only_pending_can_reject", "Chỉ job pending mới được từ chối");
        }
        if (reason == null || reason.isBlank()) {
            throw new ApiException(422, "validation_error", "reason không được rỗng");
        }
        job.setStatus(JobStatus.REJECTED);
        job.setRejectionReason(reason.trim());
        return toResponse(job);
    }

    @Transactional
    public AdminJobResponse hide(Long jobId) {
        Job job = requireJob(jobId);
        if (job.getStatus() != JobStatus.APPROVED) {
            throw new ApiException(400, "job.only_approved_can_hide", "Chỉ job approved mới được ẩn");
        }
        job.setStatus(JobStatus.HIDDEN);
        return toResponse(job);
    }

    @Transactional
    public AdminJobResponse unhide(Long jobId) {
        Job job = requireJob(jobId);
        if (job.getStatus() != JobStatus.HIDDEN) {
            throw new ApiException(400, "job.only_hidden_can_unhide", "Chỉ job hidden mới được khôi phục");
        }
        job.setStatus(JobStatus.APPROVED);
        return toResponse(job);
    }

    @Transactional
    public void delete(Long jobId) {
        Job job = requireJob(jobId);
        jobRepository.delete(job);
    }

    private Job requireJob(Long jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new ApiException(404, "job.not_found", "Không tìm thấy tin tuyển dụng"));
    }

    private JobStatus parseStatus(String value) {
        try {
            return JobStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ApiException(422, "validation_error", "status không hợp lệ");
        }
    }

    private void validatePagination(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ApiException(422, "validation_error", "page/page_size không hợp lệ");
        }
    }

    private AdminJobResponse toResponse(Job job) {
        List<Tag> tags = job.getJobTags().stream()
                .map(JobTag::getTag)
                .sorted(Comparator.comparing(Tag::getId))
                .toList();

        return new AdminJobResponse(
                job.getId(),
                job.getTitle(),
                job.getSlug(),
                job.getHrProfile().getCompanyName(),
                job.getHrProfile().getHrUserId(),
                new CategoryResponse(
                        job.getCategory().getId(),
                        job.getCategory().getName(),
                        job.getCategory().getSlug()),
                job.getJobType().getValue(),
                job.getLocation(),
                job.getTimezone(),
                job.getSalaryMin(),
                job.getSalaryMax(),
                job.getCurrency(),
                job.getDescription(),
                job.getRequirements(),
                job.getStatus().getValue(),
                job.getRejectionReason(),
                job.getViews(),
                job.getExpiresAt(),
                tags.stream().map(Tag::getName).toList(),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }
}
