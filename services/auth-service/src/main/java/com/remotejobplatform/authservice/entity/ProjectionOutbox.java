package com.remotejobplatform.authservice.entity;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "projection_outbox")
public class ProjectionOutbox {

    public enum Status {
        PENDING,
        DONE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "profile_version", nullable = false)
    private long profileVersion;

    @Column(name = "company_name", length = 150)
    private String companyName;

    @Column(name = "account_status", nullable = false, length = 20)
    private String accountStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProjectionOutbox() {
        // JPA yêu cầu constructor không tham số
    }

    public ProjectionOutbox(Long userId,
                            long profileVersion,
                            String companyName,
                            String accountStatus,
                            Instant nextAttemptAt) {
        this.userId = userId;
        this.profileVersion = profileVersion;
        this.companyName = companyName;
        this.accountStatus = accountStatus;
        this.status = Status.PENDING;
        this.attempts = 0;
        this.nextAttemptAt = nextAttemptAt;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public long getProfileVersion() {
        return profileVersion;
    }

    public String getCompanyName() {
        return companyName;
    }

    public String getAccountStatus() {
        return accountStatus;
    }

    public Status getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void replaceSnapshot(long profileVersion,
                                String companyName,
                                String accountStatus,
                                Instant nextAttemptAt) {
        this.profileVersion = profileVersion;
        this.companyName = companyName;
        this.accountStatus = accountStatus;
        this.status = Status.PENDING;
        this.attempts = 0;
        this.lastError = null;
        this.nextAttemptAt = nextAttemptAt;
    }

    public void markDone() {
        this.status = Status.DONE;
        this.lastError = null;
    }

    public void markFailed(String error, Instant nextAttemptAt) {
        this.status = Status.PENDING;
        this.attempts = this.attempts + 1;
        this.lastError = error;
        this.nextAttemptAt = nextAttemptAt;
    }
}
