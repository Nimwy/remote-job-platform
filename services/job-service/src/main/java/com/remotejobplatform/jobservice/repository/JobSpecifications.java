package com.remotejobplatform.jobservice.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.remotejobplatform.jobservice.entity.AccountStatus;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobStatus;
import com.remotejobplatform.jobservice.entity.JobTag;
import com.remotejobplatform.jobservice.entity.JobType;
import com.remotejobplatform.jobservice.entity.Tag;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

public final class JobSpecifications {

    private JobSpecifications() {
    }

    public static Specification<Job> publiclyVisible(Instant now) {
        return (root, query, cb) -> {
            Path<Instant> expiresAt = root.get("expiresAt");
            return cb.and(
                    cb.equal(root.get("status"), JobStatus.APPROVED),
                    cb.or(
                            cb.isNull(expiresAt),
                            cb.greaterThan(expiresAt, now)
                    ),
                    cb.equal(root.get("hrProfile").get("accountStatus"), AccountStatus.ACTIVE)
            );
        };
    }

    public static Specification<Job> id(Long id) {
        return (root, query, cb) -> cb.equal(root.get("id"), id);
    }

    public static Specification<Job> idIn(Collection<Long> ids) {
        return (root, query, cb) -> {
            if (ids == null || ids.isEmpty()) {
                return cb.disjunction();
            }
            return root.get("id").in(ids);
        };
    }

    public static Specification<Job> none() {
        return (root, query, cb) -> cb.disjunction();
    }

    public static Specification<Job> status(JobStatus status) {
        return (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<Job> hrUserId(Long hrUserId) {
        return (root, query, cb) -> cb.equal(root.get("hrProfile").get("hrUserId"), hrUserId);
    }

    public static Specification<Job> categoryId(Long categoryId) {
        return (root, query, cb) -> cb.equal(root.get("category").get("id"), categoryId);
    }

    public static Specification<Job> keyword(String keyword) {
        String like = "%" + keyword.toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> {
            Path<String> title = root.get("title");
            Path<String> description = root.get("description");
            return cb.or(
                    cb.like(cb.lower(title), like),
                    cb.like(cb.lower(description), like)
            );
        };
    }

    public static Specification<Job> keywordAny(Collection<String> keywords) {
        return (root, query, cb) -> {
            Path<String> title = root.get("title");
            Path<String> description = root.get("description");
            Predicate[] predicates = keywords.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .map(value -> "%" + value.toLowerCase(Locale.ROOT) + "%")
                    .flatMap(like -> java.util.stream.Stream.of(
                            cb.like(cb.lower(title), like),
                            cb.like(cb.lower(description), like)
                    ))
                    .toArray(Predicate[]::new);
            if (predicates.length == 0) {
                return cb.disjunction();
            }
            return cb.or(predicates);
        };
    }

    public static Specification<Job> slug(String slug) {
        return (root, query, cb) -> cb.equal(root.get("slug"), slug);
    }

    public static Specification<Job> companyNameIgnoreCase(String companyName) {
        String normalized = companyName.trim().toLowerCase(Locale.ROOT);
        return (root, query, cb) -> cb.equal(
                cb.lower(root.get("hrProfile").get("companyName")), normalized);
    }

    public static Specification<Job> categorySlug(String slug) {
        return (root, query, cb) -> cb.equal(root.get("category").get("slug"), slug);
    }

    public static Specification<Job> tagSlugs(List<String> slugs) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<JobTag> jobTag = subquery.from(JobTag.class);
            Join<JobTag, Tag> tag = jobTag.join("tag", JoinType.INNER);
            Path<Long> jobId = jobTag.get("job").get("id");

            subquery.select(jobId);
            subquery.where(
                    cb.equal(jobId, root.get("id")),
                    tag.get("slug").in(slugs)
            );
            return cb.exists(subquery);
        };
    }

    public static Specification<Job> jobType(String value) {
        return (root, query, cb) -> {
            try {
                return cb.equal(root.get("jobType"), JobType.fromValue(value));
            } catch (IllegalArgumentException ex) {
                return cb.disjunction();
            }
        };
    }

    public static Specification<Job> hasSalary() {
        return (root, query, cb) -> cb.or(
                cb.isNotNull(root.get("salaryMax")),
                cb.isNotNull(root.get("salaryMin"))
        );
    }

    public static Specification<Job> salaryMin(BigDecimal min) {
        return (root, query, cb) -> {
            Path<BigDecimal> salaryMax = root.get("salaryMax");
            Path<BigDecimal> salaryMin = root.get("salaryMin");
            return cb.or(
                    cb.greaterThanOrEqualTo(salaryMax, min),
                    cb.and(
                            cb.isNull(salaryMax),
                            cb.greaterThanOrEqualTo(salaryMin, min)
                    )
            );
        };
    }

    public static Specification<Job> salaryMax(BigDecimal max) {
        return (root, query, cb) -> {
            Path<BigDecimal> salaryMin = root.get("salaryMin");
            return cb.lessThanOrEqualTo(salaryMin, max);
        };
    }

    public static Specification<Job> locationContains(String location) {
        String like = "%" + location.toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> {
            Path<String> locationPath = root.get("location");
            return cb.like(cb.lower(locationPath), like);
        };
    }

    public static Specification<Job> currency(String currency) {
        String normalized = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        return (root, query, cb) -> cb.equal(cb.upper(root.get("currency")), normalized);
    }

    public static Specification<Job> timezone(String timezone) {
        return (root, query, cb) -> cb.equal(root.get("timezone"), timezone);
    }
}
