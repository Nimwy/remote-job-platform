package com.remotejobplatform.authservice.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

    public enum Role {
        HR,
        ADMIN
    }

    public enum Status {
        PENDING,
        ACTIVE,
        BLOCKING,
        BLOCKED,
        UNBLOCKING;

        /**
         * BLOCKING và BLOCKED đều phải bị coi là "không dùng được":
         * BLOCKING là trạng thái chờ Job Service xác nhận projection BLOCKED.
         */
        public boolean isBlockedLike() {
            return this == BLOCKED || this == BLOCKING;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private Role role;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "email", nullable = false, length = 255, unique = true)
    private String email;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(name = "google_id", length = 255)
    private String googleId;

    @Column(name = "company_name", length = 150)
    private String companyName;

    @Column(name = "avatar", length = 255)
    private String avatar;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private Status status;

    @Column(name = "profile_version", nullable = false)
    private long profileVersion;

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private List<UserContact> contacts = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected User() {
        // JPA yêu cầu constructor không tham số
    }

    public User(Role role,
                String name,
                String email,
                String passwordHash,
                String companyName,
                Status status) {
        this.role = role;
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.companyName = companyName;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public Role getRole() {
        return role;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getCompanyName() {
        return companyName;
    }

    public String getAvatar() {
        return avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }

    public Status getStatus() {
        return status;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getGoogleId() {
        return googleId;
    }

    public void setGoogleId(String googleId) {
        this.googleId = googleId;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public long getProfileVersion() {
        return profileVersion;
    }

    public void setProfileVersion(long profileVersion) {
        this.profileVersion = profileVersion;
    }

    public long nextProfileVersion() {
        this.profileVersion = this.profileVersion + 1;
        return this.profileVersion;
    }

    public List<UserContact> getContacts() {
        return contacts;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setCompanyName(String companyName) {
        this.companyName = companyName;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
