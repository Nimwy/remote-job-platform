package com.remotejobplatform.jobservice.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.BatchSize;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

@Entity
@Table(name = "hr_profiles")
public class HrProfile {

    @Id
    @Column(name = "hr_user_id", nullable = false, updatable = false)
    private Long hrUserId;

    @Column(name = "company_name", nullable = false, length = 150)
    private String companyName;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_status", nullable = false, length = 20)
    private AccountStatus accountStatus;

    @Column(name = "profile_version", nullable = false)
    private long profileVersion;

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    @OneToMany(mappedBy = "hrProfile", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private List<HrProfileContact> contacts = new ArrayList<>();

    protected HrProfile() {
        // JPA yêu cầu constructor không tham số
    }

    public HrProfile(Long hrUserId,
                     String companyName,
                     AccountStatus accountStatus,
                     long profileVersion,
                     Instant syncedAt) {
        this.hrUserId = hrUserId;
        this.companyName = companyName;
        this.accountStatus = accountStatus;
        this.profileVersion = profileVersion;
        this.syncedAt = syncedAt;
    }

    public Long getHrUserId() {
        return hrUserId;
    }

    public String getCompanyName() {
        return companyName;
    }

    public void setCompanyName(String companyName) {
        this.companyName = companyName;
    }

    public AccountStatus getAccountStatus() {
        return accountStatus;
    }

    public void setAccountStatus(AccountStatus accountStatus) {
        this.accountStatus = accountStatus;
    }

    public long getProfileVersion() {
        return profileVersion;
    }

    public void setProfileVersion(long profileVersion) {
        this.profileVersion = profileVersion;
    }

    public Instant getSyncedAt() {
        return syncedAt;
    }

    public void setSyncedAt(Instant syncedAt) {
        this.syncedAt = syncedAt;
    }

    public List<HrProfileContact> getContacts() {
        return contacts;
    }
}