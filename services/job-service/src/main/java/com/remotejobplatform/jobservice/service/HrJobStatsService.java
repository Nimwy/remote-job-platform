package com.remotejobplatform.jobservice.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.HrStatsResponse;
import com.remotejobplatform.jobservice.entity.JobStatus;
import com.remotejobplatform.jobservice.repository.JobRepository;

@Service
public class HrJobStatsService {

    private final JobRepository jobRepository;

    public HrJobStatsService(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Transactional(readOnly = true)
    public HrStatsResponse stats(Long hrUserId) {
        long draft = count(hrUserId, JobStatus.DRAFT);
        long pending = count(hrUserId, JobStatus.PENDING);
        long approved = count(hrUserId, JobStatus.APPROVED);
        long rejected = count(hrUserId, JobStatus.REJECTED);
        long closed = count(hrUserId, JobStatus.CLOSED);
        long hidden = count(hrUserId, JobStatus.HIDDEN);
        long expired = count(hrUserId, JobStatus.EXPIRED);

        long total = draft + pending + approved + rejected + closed + hidden + expired;

        return new HrStatsResponse(total, draft, pending, approved, rejected, closed, hidden, expired);
    }

    private long count(Long hrUserId, JobStatus status) {
        return jobRepository.countByHrProfileHrUserIdAndStatus(hrUserId, status);
    }
}
