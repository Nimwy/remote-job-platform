package com.remotejobplatform.jobservice.entity;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class JobTagId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "tag_id", nullable = false)
    private Long tagId;

    protected JobTagId() {
        // JPA yêu cầu constructor không tham số
    }

    public JobTagId(Long jobId, Long tagId) {
        this.jobId = jobId;
        this.tagId = tagId;
    }

    public Long getJobId() {
        return jobId;
    }

    public Long getTagId() {
        return tagId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof JobTagId other)) {
            return false;
        }
        return Objects.equals(jobId, other.jobId)
                && Objects.equals(tagId, other.tagId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(jobId, tagId);
    }
}