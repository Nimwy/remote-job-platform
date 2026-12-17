package com.remotejobplatform.jobservice.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.jobservice.entity.AccountStatus;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobStatus;

public interface JobRepository extends JpaRepository<Job, Long>, JpaSpecificationExecutor<Job> {

    @Modifying(flushAutomatically = true)
    @Query("update Job j set j.views = j.views + 1 where j.id = :jobId")
    int incrementViews(@Param("jobId") Long jobId);

    Optional<Job> findByIdAndHrProfileHrUserId(Long id, Long hrUserId);

    Page<Job> findByHrProfileHrUserId(Long hrUserId, Pageable pageable);

    Page<Job> findByHrProfileHrUserIdAndStatus(Long hrUserId, JobStatus status, Pageable pageable);

    @Query("select j.slug from Job j")
    List<String> findAllSlugs();

    @Query("select distinct j.location from Job j where j.location is not null and trim(j.location) <> ''")
    List<String> findDistinctLocations();

    @Query("""
            select distinct trim(j.location)
              from Job j
             where j.status = :approved
               and (j.expiresAt is null or j.expiresAt > :now)
               and j.hrProfile.accountStatus = :active
               and j.location is not null
               and trim(j.location) <> ''
            """)
    List<String> findDistinctPublicLocations(@Param("approved") JobStatus approved,
                                             @Param("active") AccountStatus active,
                                             @Param("now") Instant now);

    @Query("""
            select j.hrProfile.companyName, count(j)
              from Job j
             where j.status = :approved
               and (j.expiresAt is null or j.expiresAt > :now)
               and j.hrProfile.accountStatus = :active
               and j.hrProfile.companyName is not null
               and trim(j.hrProfile.companyName) <> ''
             group by j.hrProfile.companyName
             order by count(j) desc, j.hrProfile.companyName asc
            """)
    List<Object[]> countPublicJobsByCompany(@Param("approved") JobStatus approved,
                                            @Param("active") AccountStatus active,
                                            @Param("now") Instant now);

    long countByHrProfileHrUserIdAndStatus(Long hrUserId, JobStatus status);

    @Query("""
            select j.hrProfile.hrUserId, count(j)
              from Job j
             where j.hrProfile.hrUserId in :hrUserIds
             group by j.hrProfile.hrUserId
            """)
    List<Object[]> countByHrUserIds(@Param("hrUserIds") Collection<Long> hrUserIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Job j
               set j.status = :expired
             where j.status = :approved
               and j.expiresAt is not null
               and j.expiresAt < :now
            """)
    int expireApprovedJobs(@Param("approved") JobStatus approved,
                           @Param("expired") JobStatus expired,
                           @Param("now") Instant now);
}
