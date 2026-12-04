package com.remotejobplatform.jobservice.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.jobservice.entity.HrProfile;

import jakarta.persistence.LockModeType;

public interface HrProfileRepository extends JpaRepository<HrProfile, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from HrProfile p where p.hrUserId = :hrUserId")
    Optional<HrProfile> findByIdForUpdate(@Param("hrUserId") Long hrUserId);
}
