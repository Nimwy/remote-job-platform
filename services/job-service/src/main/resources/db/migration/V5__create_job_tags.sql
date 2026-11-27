CREATE TABLE job_tags (
    job_id BIGINT NOT NULL,
    tag_id BIGINT NOT NULL,

    CONSTRAINT pk_job_tags PRIMARY KEY (job_id, tag_id),

    CONSTRAINT fk_job_tags_job
        FOREIGN KEY (job_id) REFERENCES jobs (id)
        ON DELETE CASCADE,

    CONSTRAINT fk_job_tags_tag
        FOREIGN KEY (tag_id) REFERENCES tags (id)
        ON DELETE RESTRICT
);

CREATE INDEX ix_job_tags_tag_id
    ON job_tags (tag_id, job_id);