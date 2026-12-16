package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.entity.Category;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobTag;
import com.remotejobplatform.jobservice.entity.Tag;
import com.remotejobplatform.jobservice.repository.CategoryRepository;
import com.remotejobplatform.jobservice.repository.JobRepository;
import com.remotejobplatform.jobservice.repository.JobSpecifications;
import com.remotejobplatform.jobservice.repository.TagRepository;

@Service
public class JobRetrievalService {

    private static final Set<String> STOPWORDS = Set.copyOf(List.of(
            "the", "a", "an", "and", "or", "for", "to", "of", "in", "on", "at", "with",
            "is", "are", "am", "do", "does", "can", "could", "please", "me", "my", "i",
            "you", "we", "what", "how", "any", "there", "about", "find", "show", "list",
            "which", "remote", "job", "jobs", "salary", "above", "below", "over", "under",
            "usd", "vnd", "eur", "sgd", "jpy", "gbp", "position", "positions",
            "available", "it", "pay", "paying", "paid", "highest", "lowest", "top", "best",
            "most", "maximum", "max", "minimum", "min", "cao", "nhất", "nhat", "thấp", "thap",
            "lớn", "lon", "nhỏ", "nho",
            "tìm", "kiếm", "việc", "làm", "remote", "lương", "luong", "trên", "dưới",
            "của", "cho", "với", "một", "những", "này", "đó", "là", "gì",
            "như", "thế", "nào", "nao", "vậy", "vay", "ở", "tại", "và", "có", "không", "tôi",
            "bạn", "giúp", "được", "bao", "nhiêu", "muốn", "cần", "hỏi",
            "tuyển", "dụng", "ứng", "viên", "địa", "điểm", "giờ", "ngày", "mới",
            "tim", "kiem", "viec", "lam", "co", "khong", "muon", "can", "hoi",
            "tren", "duoi", "cua", "voi", "mot", "nhung", "nay", "do", "la",
            "gi", "nhu", "the", "o", "tai", "va", "toi", "ban", "giup", "duoc",
            "bao", "nhieu", "tuyen", "dung", "ung", "vien", "dia", "diem", "gio",
            "ngay", "moi", "thu", "nhập", "nhap", "trả", "tra"));

    private static final Pattern SALARY_PATTERN = Pattern.compile(
            "(?i)(?:salary|lương|luong|from|từ|tu|above|trên|tren|over|min(?:imum)?)\\D{0,12}(\\d{1,7})");

    private final JobRepository jobRepository;
    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;

    public JobRetrievalService(JobRepository jobRepository,
                               CategoryRepository categoryRepository,
                               TagRepository tagRepository) {
        this.jobRepository = jobRepository;
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
    }

    @Transactional(readOnly = true)
    public List<JobContext> retrieve(String message, int maxJobs) {
        String lower = message == null ? "" : message.toLowerCase(Locale.ROOT);
        List<Specification<Job>> specs = new ArrayList<>();
        specs.add(JobSpecifications.publiclyVisible(Instant.now()));

        List<String> matchedTerms = new ArrayList<>();
        List<Category> categories = categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc();
        for (Category category : categories) {
            if (containsTerm(lower, category.getName()) || containsTerm(lower, category.getSlug())) {
                specs.add(JobSpecifications.categorySlug(category.getSlug()));
                matchedTerms.add(category.getName().toLowerCase(Locale.ROOT));
                matchedTerms.add(category.getSlug().toLowerCase(Locale.ROOT));
                break;
            }
        }

        List<Tag> tags = tagRepository.findAllByActiveTrueOrderByNameAscIdAsc();
        List<Tag> matchedTags = tags.stream()
                .filter(tag -> containsTerm(lower, tag.getName()) || containsTerm(lower, tag.getSlug()))
                .toList();
        List<String> tagSlugs = matchedTags.stream().map(Tag::getSlug).distinct().toList();
        if (!tagSlugs.isEmpty()) {
            specs.add(JobSpecifications.tagSlugs(tagSlugs));
            matchedTags.forEach(tag -> {
                matchedTerms.add(tag.getName().toLowerCase(Locale.ROOT));
                matchedTerms.add(tag.getSlug().toLowerCase(Locale.ROOT));
            });
        }

        // Khi đã khớp tag/category thì không lọc thêm bằng từ khoá tự do,
        // tránh các từ đệm trong câu hỏi làm rỗng kết quả.
        if (matchedTerms.isEmpty()) {
            List<String> keywords = keywords(lower, matchedTerms);
            if (!keywords.isEmpty()) {
                specs.add(JobSpecifications.keywordAny(keywords));
            }
        }

        String jobType = detectJobType(lower);
        if (jobType != null) {
            specs.add(JobSpecifications.jobType(jobType));
        }

        BigDecimal salaryMin = parseSalary(lower);
        if (salaryMin != null) {
            specs.add(JobSpecifications.salaryMin(salaryMin));
        }

        boolean highestSalary = asksHighestSalary(lower);
        boolean lowestSalary = !highestSalary && asksLowestSalary(lower);
        if (highestSalary || lowestSalary) {
            specs.add(JobSpecifications.hasSalary());
        }

        Sort sort;
        if (highestSalary) {
            sort = Sort.by(
                    Sort.Order.desc("salaryMax").nullsLast(),
                    Sort.Order.desc("salaryMin").nullsLast(),
                    Sort.Order.desc("id")
            );
        } else if (lowestSalary) {
            sort = Sort.by(
                    Sort.Order.asc("salaryMin").nullsLast(),
                    Sort.Order.asc("salaryMax").nullsLast(),
                    Sort.Order.desc("id")
            );
        } else {
            sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        }

        int size = Math.max(1, Math.min(maxJobs, 10));
        Pageable pageable = PageRequest.of(0, size, sort);

        return jobRepository.findAll(Specification.allOf(specs), pageable)
                .getContent()
                .stream()
                .map(this::toContext)
                .toList();
    }

    private JobContext toContext(Job job) {
        List<String> tags = job.getJobTags().stream()
                .map(JobTag::getTag)
                .map(Tag::getName)
                .toList();
        return new JobContext(
                job.getId(),
                job.getTitle(),
                job.getSlug(),
                job.getHrProfile().getCompanyName(),
                job.getCategory().getName(),
                job.getJobType().getValue(),
                job.getLocation(),
                job.getTimezone(),
                job.getSalaryMin(),
                job.getSalaryMax(),
                job.getCurrency(),
                tags,
                truncate(job.getDescription(), 700),
                truncate(job.getRequirements(), 500),
                job.getExpiresAt(),
                "/jobs/" + job.getSlug() + "-" + job.getId()
        );
    }

    private List<String> keywords(String lower, List<String> matchedTerms) {
        return Arrays.stream(lower.split("[^\\p{L}\\p{N}]+"))
                .filter(token -> token.length() >= 2)
                .filter(token -> token.chars().anyMatch(Character::isLetter))
                .filter(token -> !STOPWORDS.contains(token))
                .filter(token -> !matchedTerms.contains(token))
                .distinct()
                .limit(8)
                .toList();
    }

    private boolean containsTerm(String lower, String term) {
        if (term == null || term.isBlank() || term.length() < 2) {
            return false;
        }
        return lower.contains(term.toLowerCase(Locale.ROOT));
    }

    private String detectJobType(String lower) {
        if (lower.contains("full-time") || lower.contains("fulltime") || lower.contains("toàn thời gian")) {
            return "fulltime";
        }
        if (lower.contains("part-time") || lower.contains("parttime") || lower.contains("bán thời gian")) {
            return "parttime";
        }
        if (lower.contains("freelance")) {
            return "freelance";
        }
        if (lower.contains("contract") || lower.contains("hợp đồng")) {
            return "contract";
        }
        return null;
    }

    private boolean asksHighestSalary(String lower) {
        if (!hasSalaryContext(lower)) {
            return false;
        }
        return containsAny(lower,
                "cao nhất", "cao nhat", "lớn nhất", "lon nhat",
                "highest", "maximum", "max salary", "top salary", "top paying", "top-paying",
                "best paying", "best-paid", "highest-paid", "highest pay");
    }

    private boolean asksLowestSalary(String lower) {
        if (!hasSalaryContext(lower)) {
            return false;
        }
        return containsAny(lower,
                "thấp nhất", "thap nhat", "nhỏ nhất", "nho nhat",
                "lowest", "minimum", "min salary");
    }

    private boolean hasSalaryContext(String lower) {
        return containsAny(lower, "lương", "luong", "salary", "pay", "thu nhập", "thu nhap", "trả");
    }

    private boolean containsAny(String lower, String... phrases) {
        for (String phrase : phrases) {
            if (lower.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private BigDecimal parseSalary(String lower) {
        Matcher matcher = SALARY_PATTERN.matcher(lower);
        if (!matcher.find()) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(matcher.group(1));
            return value.compareTo(BigDecimal.ZERO) > 0 ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replaceAll("\\s+", " ").trim();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max) + "...";
    }

    public record JobContext(
            Long id,
            String title,
            String slug,
            String company,
            String category,
            String jobType,
            String location,
            String timezone,
            BigDecimal salaryMin,
            BigDecimal salaryMax,
            String currency,
            List<String> tags,
            String description,
            String requirements,
            Instant expiresAt,
            String url
    ) {
    }
}
