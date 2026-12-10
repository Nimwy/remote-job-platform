package com.remotejobplatform.jobservice.service;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.entity.JobStatus;
import com.remotejobplatform.jobservice.repository.JobRepository;

/**
 * Đồng bộ trạng thái trong DB: approved + quá hạn -> expired.
 * Public query vẫn tự kiểm tra expires_at, nên scheduler chỉ để dữ liệu nhất quán
 * (Python không có bước này, dẫn tới trạng thái expired "chết").
 */
@Component
public class JobExpirationScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobExpirationScheduler.class);

    private final JobRepository jobRepository;

    public JobExpirationScheduler(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Scheduled(fixedDelayString = "${app.expiration.interval-ms:300000}")
    @Transactional
    public void expireOverdueJobs() {
        try {
            int updated = jobRepository.expireApprovedJobs(
                    JobStatus.APPROVED, JobStatus.EXPIRED, Instant.now());
            if (updated > 0) {
                log.info("Expired {} approved job(s)", updated);
            }
        } catch (RuntimeException ex) {
            log.warn("Job expiration run failed: {}", ex.getMessage());
        }
    }
}
