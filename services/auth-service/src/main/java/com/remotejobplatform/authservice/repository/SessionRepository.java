package com.remotejobplatform.authservice.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.remotejobplatform.authservice.entity.Session;

public interface SessionRepository extends JpaRepository<Session, Long> {

    Optional<Session> findByTokenHash(String tokenHash);

    void deleteByTokenHash(String tokenHash);

    @Modifying
    @Query("delete from Session s where s.user.id = :userId")
    int deleteForUser(@Param("userId") Long userId);

    @Modifying
    @Query("delete from Session s where s.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
