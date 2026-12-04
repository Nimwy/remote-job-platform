package com.remotejobplatform.jobservice.entity;

import java.time.Instant;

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
@Table(name = "job_views")
public class JobView {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private Job job;

    @Column(name = "visitor_key", nullable = false, length = 64)
    private String visitorKey;

    @Column(name = "viewed_at", nullable = false)
    private Instant viewedAt;

    protected JobView() {
        // JPA yêu cầu constructor không tham số
    }

    public JobView(Job job, String visitorKey, Instant viewedAt) {
        this.job = job;
        this.visitorKey = visitorKey;
        this.viewedAt = viewedAt;
    }

    public Long getId() {
        return id;
    }

    public Job getJob() {
        return job;
    }

    public String getVisitorKey() {
        return visitorKey;
    }

    public Instant getViewedAt() {
        return viewedAt;
    }
}
