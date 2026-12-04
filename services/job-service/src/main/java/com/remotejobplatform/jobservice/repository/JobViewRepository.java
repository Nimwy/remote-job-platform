package com.remotejobplatform.jobservice.repository;

import java.time.OffsetDateTime;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.jobservice.entity.JobView;

public interface JobViewRepository extends JpaRepository<JobView, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO job_views (job_id, visitor_key, viewed_at)
            VALUES (:jobId, :visitorKey, :viewedAt)
            ON CONFLICT (job_id, visitor_key) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("jobId") Long jobId,
                       @Param("visitorKey") String visitorKey,
                       @Param("viewedAt") OffsetDateTime viewedAt);

    @Modifying
    @Query(value = """
            UPDATE job_views
            SET viewed_at = :viewedAt
            WHERE job_id = :jobId
              AND visitor_key = :visitorKey
              AND viewed_at < :cutoff
            """, nativeQuery = true)
    int touchIfOlderThan(@Param("jobId") Long jobId,
                         @Param("visitorKey") String visitorKey,
                         @Param("viewedAt") OffsetDateTime viewedAt,
                         @Param("cutoff") OffsetDateTime cutoff);
}
