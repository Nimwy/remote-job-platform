package com.remotejobplatform.authservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ProjectionRetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(ProjectionRetryScheduler.class);

    private final ProjectionSyncService projectionSyncService;

    public ProjectionRetryScheduler(ProjectionSyncService projectionSyncService) {
        this.projectionSyncService = projectionSyncService;
    }

    @Scheduled(fixedDelayString = "${app.projection.retry-interval-ms:30000}")
    public void retryPendingProjections() {
        try {
            int attempted = projectionSyncService.retryDue();
            if (attempted > 0) {
                log.info("Projection retry processed {} outbox row(s)", attempted);
            }
        } catch (RuntimeException ex) {
            log.warn("Projection retry run failed: {}", ex.getMessage());
        }
    }
}
