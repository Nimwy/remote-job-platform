package com.remotejobplatform.jobservice.entity;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "hr_profile_contacts")
public class HrProfileContact {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "hr_user_id", nullable = false)
    private HrProfile hrProfile;

    @Column(name = "channel", nullable = false, length = 20)
    private String channel;

    @Column(name = "value", nullable = false, length = 255)
    private String value;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected HrProfileContact() {
        // JPA yêu cầu constructor không tham số
    }

    public HrProfileContact(HrProfile hrProfile, String channel, String value) {
        this.hrProfile = hrProfile;
        this.channel = channel;
        this.value = value;
    }

    public Long getId() {
        return id;
    }

    public HrProfile getHrProfile() {
        return hrProfile;
    }

    public String getChannel() {
        return channel;
    }

    public String getValue() {
        return value;
    }
}
