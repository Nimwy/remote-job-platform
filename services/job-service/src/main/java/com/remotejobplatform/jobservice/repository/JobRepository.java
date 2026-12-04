package com.remotejobplatform.jobservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.jobservice.entity.Job;

public interface JobRepository extends JpaRepository<Job, Long>, JpaSpecificationExecutor<Job> {

    @Modifying(flushAutomatically = true)
    @Query("update Job j set j.views = j.views + 1 where j.id = :jobId")
    int incrementViews(@Param("jobId") Long jobId);
}
