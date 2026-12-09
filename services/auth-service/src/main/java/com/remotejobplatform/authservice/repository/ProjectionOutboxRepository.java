package com.remotejobplatform.authservice.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.remotejobplatform.authservice.entity.ProjectionOutbox;

public interface ProjectionOutboxRepository extends JpaRepository<ProjectionOutbox, Long> {

    Optional<ProjectionOutbox> findByUserId(Long userId);

    List<ProjectionOutbox> findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(
            ProjectionOutbox.Status status, Instant now);
}
