package com.remotejobplatform.jobservice.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.JobDetailResponse;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.mapper.JobMapper;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.JobSpecifications;
import com.remotejobplatform.jobservice.repository.JobViewRepository;

import io.micrometer.core.instrument.MeterRegistry;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class JobDetailService {

    private static final Duration VIEW_WINDOW = Duration.ofHours(24);

    private final JobRepository jobRepository;
    private final JobViewRepository jobViewRepository;
    private final JobMapper jobMapper;
    private final MeterRegistry meterRegistry;

    @PersistenceContext
    private EntityManager entityManager;

    public JobDetailService(JobRepository jobRepository,
                            JobViewRepository jobViewRepository,
                            JobMapper jobMapper,
                            MeterRegistry meterRegistry) {
        this.jobRepository = jobRepository;
        this.jobViewRepository = jobViewRepository;
        this.jobMapper = jobMapper;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public JobDetailResponse getPublicJob(Long jobId, String visitorKey) {
        Job job = jobRepository.findOne(Specification.allOf(
                        JobSpecifications.publiclyVisible(OffsetDateTime.now(ZoneOffset.UTC).toInstant()),
                        JobSpecifications.id(jobId)))
                .orElseThrow(() -> new ApiException(404, "job.not_found", "Không tìm thấy tin tuyển dụng"));

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int inserted = jobViewRepository.insertIfAbsent(jobId, visitorKey, now);
        int updated = inserted == 0
                ? jobViewRepository.touchIfOlderThan(jobId, visitorKey, now, now.minus(VIEW_WINDOW))
                : 0;

        if (inserted > 0 || updated > 0) {
            jobRepository.incrementViews(jobId);
            entityManager.refresh(job);
            meterRegistry.counter("job.views", "result", "counted").increment();
        } else {
            meterRegistry.counter("job.views", "result", "deduplicated").increment();
        }

        return jobMapper.toDetail(job);
    }
}
