package com.remotejobplatform.jobservice.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "job_tags")
public class JobTag {

    @EmbeddedId
    private JobTagId id;

    @MapsId("jobId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    private Job job;

    @MapsId("tagId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tag_id", nullable = false)
    private Tag tag;

    protected JobTag() {
        // JPA yêu cầu constructor không tham số
    }

    public JobTag(Job job, Tag tag) {
        this.job = job;
        this.tag = tag;
        this.id = new JobTagId();
    }

    public JobTagId getId() {
        return id;
    }

    public Job getJob() {
        return job;
    }

    public Tag getTag() {
        return tag;
    }
}