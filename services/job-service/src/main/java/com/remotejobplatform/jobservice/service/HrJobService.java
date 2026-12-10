package com.remotejobplatform.jobservice.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.CategoryResponse;
import com.remotejobplatform.jobservice.dto.HrJobResponse;
import com.remotejobplatform.jobservice.dto.JobCreateRequest;
import com.remotejobplatform.jobservice.dto.JobUpdateRequest;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.entity.AccountStatus;
import com.remotejobplatform.jobservice.entity.Category;
import com.remotejobplatform.jobservice.entity.HrProfile;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobStatus;
import com.remotejobplatform.jobservice.entity.JobTag;
import com.remotejobplatform.jobservice.entity.JobType;
import com.remotejobplatform.jobservice.entity.Tag;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.repository.CategoryRepository;
import com.remotejobplatform.jobservice.repository.HrProfileRepository;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.TagRepository;

@Service
public class HrJobService {

    private static final Set<String> CURRENCIES =
            Set.of("VND", "USD", "EUR", "SGD", "JPY", "GBP");

    private static final Set<String> SUBSTANTIVE_FIELDS = Set.of(
            "title", "description", "requirements", "salaryMin", "salaryMax",
            "location", "jobType", "categoryId", "tagIds"
    );

    private final JobRepository jobRepository;
    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;
    private final HrProfileRepository hrProfileRepository;
    private final SlugService slugService;

    public HrJobService(JobRepository jobRepository,
                        CategoryRepository categoryRepository,
                        TagRepository tagRepository,
                        HrProfileRepository hrProfileRepository,
                        SlugService slugService) {
        this.jobRepository = jobRepository;
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
        this.hrProfileRepository = hrProfileRepository;
        this.slugService = slugService;
    }

    @Transactional
    public HrJobResponse create(Long hrUserId, JobCreateRequest request) {
        HrProfile profile = requireActiveProfile(hrUserId);
        Category category = requireActiveCategory(request.categoryId());
        JobType jobType = parseJobType(request.jobType());
        validateSalary(request.salaryMin(), request.salaryMax());
        validateCurrency(request.currency());
        validateExpiresAt(request.expiresAt());

        Job job = new Job(
                profile,
                category,
                request.title().trim(),
                slugService.uniqueSlug(
                        slugService.slugify(request.title()),
                        new HashSet<>(jobRepository.findAllSlugs())),
                jobType,
                request.description(),
                request.requirements(),
                JobStatus.DRAFT
        );

        job.setLocation(request.location().trim());
        job.setTimezone(trimToNull(request.timezone()));
        job.setSalaryMin(request.salaryMin());
        job.setSalaryMax(request.salaryMax());
        job.setCurrency(upperToNull(request.currency()));
        job.setExpiresAt(request.expiresAt());

        replaceTags(job, request.tagIds());
        jobRepository.save(job);
        return toResponse(job);
    }

    @Transactional(readOnly = true)
    public PageResponse<HrJobResponse> list(Long hrUserId,
                                            String status,
                                            int page,
                                            int pageSize) {
        requireActiveProfile(hrUserId);
        validatePagination(page, pageSize);

        Pageable pageable = PageRequest.of(
                page - 1,
                pageSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Page<Job> jobs = status == null || status.isBlank()
                ? jobRepository.findByHrProfileHrUserId(hrUserId, pageable)
                : jobRepository.findByHrProfileHrUserIdAndStatus(
                        hrUserId, parseStatus(status), pageable);

        return PageResponse.from(jobs.map(this::toResponse));
    }

    @Transactional(readOnly = true)
    public HrJobResponse get(Long hrUserId, Long jobId) {
        requireActiveProfile(hrUserId);
        return toResponse(requireOwnedJob(hrUserId, jobId));
    }

    @Transactional
    public HrJobResponse update(Long hrUserId, Long jobId, JobUpdateRequest request) {
        requireActiveProfile(hrUserId);
        Job job = requireOwnedJob(hrUserId, jobId);

        Set<String> changed = new HashSet<>();
        boolean substantiveChanged = false;

        if (request.title() != null) {
            String title = request.title().trim();
            if (title.isEmpty()) {
                throw new ApiException(422, "validation_error", "title không được rỗng");
            }
            if (!title.equals(job.getTitle())) {
                job.setTitle(title);
                job.setSlug(slugService.uniqueSlug(
                        slugService.slugify(title),
                        new HashSet<>(jobRepository.findAllSlugs())));
                substantiveChanged = true;
            }
            changed.add("title");
        }

        if (request.categoryId() != null
                && !request.categoryId().equals(job.getCategory().getId())) {
            job.setCategory(requireActiveCategory(request.categoryId()));
            substantiveChanged = true;
            changed.add("categoryId");
        }

        if (request.jobType() != null) {
            JobType jobType = parseJobType(request.jobType());
            if (jobType != job.getJobType()) {
                job.setJobType(jobType);
                substantiveChanged = true;
                changed.add("jobType");
            }
        }

        if (request.description() != null) {
            if (request.description().isBlank()) {
                throw new ApiException(422, "validation_error", "description không được rỗng");
            }
            if (!request.description().equals(job.getDescription())) {
                job.setDescription(request.description());
                substantiveChanged = true;
                changed.add("description");
            }
        }

        if (request.requirements() != null) {
            if (request.requirements().isBlank()) {
                throw new ApiException(422, "validation_error", "requirements không được rỗng");
            }
            if (!request.requirements().equals(job.getRequirements())) {
                job.setRequirements(request.requirements());
                substantiveChanged = true;
                changed.add("requirements");
            }
        }

        if (request.location() != null) {
            String location = request.location().trim();
            if (location.isEmpty()) {
                throw new ApiException(422, "validation_error", "location không được rỗng");
            }
            if (!location.equals(job.getLocation())) {
                job.setLocation(location);
                substantiveChanged = true;
                changed.add("location");
            }
        }

        if (request.timezone() != null) {
            job.setTimezone(trimToNull(request.timezone()));
        }

        if (request.salaryMin() != null && request.salaryMin().compareTo(job.getSalaryMin() == null
                ? BigDecimal.valueOf(-1) : job.getSalaryMin()) != 0) {
            job.setSalaryMin(request.salaryMin());
            substantiveChanged = true;
            changed.add("salaryMin");
        }

        if (request.salaryMax() != null && request.salaryMax().compareTo(job.getSalaryMax() == null
                ? BigDecimal.valueOf(-1) : job.getSalaryMax()) != 0) {
            job.setSalaryMax(request.salaryMax());
            substantiveChanged = true;
            changed.add("salaryMax");
        }

        if (request.currency() != null) {
            validateCurrency(request.currency());
            job.setCurrency(upperToNull(request.currency()));
        }

        if (request.expiresAt() != null) {
            validateExpiresAt(request.expiresAt());
            job.setExpiresAt(request.expiresAt());
        }

        if (request.tagIds() != null) {
            List<Long> currentTagIds = job.getJobTags().stream()
                    .map(jobTag -> jobTag.getTag().getId())
                    .sorted()
                    .toList();
            List<Long> requestedTagIds = request.tagIds().stream().sorted().toList();
            if (!currentTagIds.equals(requestedTagIds)) {
                replaceTags(job, request.tagIds());
                substantiveChanged = true;
                changed.add("tagIds");
            }
        }

        validateSalary(job.getSalaryMin(), job.getSalaryMax());

        boolean touchesSubstantive = changed.stream().anyMatch(SUBSTANTIVE_FIELDS::contains);
        if (job.getStatus() == JobStatus.APPROVED && substantiveChanged && touchesSubstantive) {
            job.setStatus(JobStatus.PENDING);
            job.setRejectionReason(null);
        }

        return toResponse(job);
    }

    @Transactional
    public HrJobResponse submit(Long hrUserId, Long jobId) {
        requireActiveProfile(hrUserId);
        Job job = requireOwnedJob(hrUserId, jobId);

        if (job.getStatus() != JobStatus.DRAFT && job.getStatus() != JobStatus.REJECTED) {
            throw new ApiException(400, "job.only_draft_or_rejected_can_submit",
                    "Chỉ job draft hoặc rejected mới được gửi duyệt");
        }
        if (job.getLocation() == null || job.getLocation().isBlank()) {
            throw new ApiException(400, "job.location_required", "Vui lòng nhập địa điểm trước khi gửi duyệt");
        }

        job.setStatus(JobStatus.PENDING);
        job.setRejectionReason(null);
        return toResponse(job);
    }

    @Transactional
    public HrJobResponse close(Long hrUserId, Long jobId) {
        requireActiveProfile(hrUserId);
        Job job = requireOwnedJob(hrUserId, jobId);

        if (job.getStatus() != JobStatus.APPROVED) {
            throw new ApiException(400, "job.only_approved_can_close", "Chỉ job đã approved mới được đóng");
        }

        job.setStatus(JobStatus.CLOSED);
        return toResponse(job);
    }

    @Transactional
    public void delete(Long hrUserId, Long jobId) {
        requireActiveProfile(hrUserId);
        Job job = requireOwnedJob(hrUserId, jobId);

        Set<JobStatus> allowed = Set.of(
                JobStatus.DRAFT, JobStatus.REJECTED, JobStatus.CLOSED, JobStatus.EXPIRED);
        if (!allowed.contains(job.getStatus())) {
            throw new ApiException(400, "job.cannot_delete_status",
                    "Không thể xóa job ở trạng thái hiện tại");
        }

        jobRepository.delete(job);
    }

    private HrProfile requireActiveProfile(Long hrUserId) {
        HrProfile profile = hrProfileRepository.findById(hrUserId)
                .orElseThrow(() -> new ApiException(403, "hr.profile_not_synced",
                        "Hồ sơ HR chưa được đồng bộ, vui lòng thử lại sau"));
        if (profile.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(403, "auth.hr_not_active", "Tài khoản HR chưa được duyệt hoặc đã bị khoá");
        }
        return profile;
    }

    private Job requireOwnedJob(Long hrUserId, Long jobId) {
        return jobRepository.findByIdAndHrProfileHrUserId(jobId, hrUserId)
                .orElseThrow(() -> new ApiException(404, "job.not_found", "Không tìm thấy tin tuyển dụng"));
    }

    private Category requireActiveCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .filter(Category::isActive)
                .orElseThrow(() -> new ApiException(400, "job.category_invalid", "Category không hợp lệ"));
    }

    private void replaceTags(Job job, List<Long> tagIds) {
        job.getJobTags().clear();
        if (tagIds == null || tagIds.isEmpty()) {
            return;
        }

        List<Long> distinct = tagIds.stream().distinct().toList();
        List<Tag> tags = tagRepository.findAllById(distinct);
        if (tags.size() != distinct.size() || tags.stream().anyMatch(tag -> !tag.isActive())) {
            throw new ApiException(400, "job.tag_invalid", "Tag không hợp lệ");
        }

        List<Tag> sorted = new ArrayList<>(tags);
        sorted.sort(Comparator.comparing(Tag::getId));
        for (Tag tag : sorted) {
            job.getJobTags().add(new JobTag(job, tag));
        }
    }

    private JobType parseJobType(String value) {
        try {
            return JobType.fromValue(value.trim().toLowerCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ApiException(422, "validation_error", "job_type không hợp lệ");
        }
    }

    private JobStatus parseStatus(String value) {
        try {
            return JobStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ApiException(422, "validation_error", "status không hợp lệ");
        }
    }

    private void validateSalary(BigDecimal salaryMin, BigDecimal salaryMax) {
        if (salaryMin != null && salaryMax != null && salaryMin.compareTo(salaryMax) > 0) {
            throw new ApiException(400, "job.salary_invalid",
                    "salary_min phải nhỏ hơn hoặc bằng salary_max");
        }
    }

    private void validateCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return;
        }
        if (!CURRENCIES.contains(currency.trim().toUpperCase(Locale.ROOT))) {
            throw new ApiException(422, "validation_error", "currency không hợp lệ");
        }
    }

    private void validateExpiresAt(Instant expiresAt) {
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw new ApiException(422, "validation_error", "expires_at phải ở tương lai");
        }
    }

    private void validatePagination(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ApiException(422, "validation_error", "page/page_size không hợp lệ");
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String upperToNull(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private HrJobResponse toResponse(Job job) {
        List<Tag> tags = job.getJobTags().stream()
                .map(JobTag::getTag)
                .sorted(Comparator.comparing(Tag::getId))
                .toList();

        return new HrJobResponse(
                job.getId(),
                job.getTitle(),
                job.getSlug(),
                new CategoryResponse(
                        job.getCategory().getId(),
                        job.getCategory().getName(),
                        job.getCategory().getSlug()),
                job.getJobType().getValue(),
                job.getLocation(),
                job.getTimezone(),
                job.getSalaryMin(),
                job.getSalaryMax(),
                job.getCurrency(),
                job.getDescription(),
                job.getRequirements(),
                job.getStatus().getValue(),
                job.getRejectionReason(),
                job.getViews(),
                job.getExpiresAt(),
                tags.stream().map(Tag::getName).toList(),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }
}
