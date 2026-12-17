package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.ContactInfo;
import com.remotejobplatform.jobservice.entity.Category;
import com.remotejobplatform.jobservice.entity.HrProfileContact;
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
            "ngay", "moi", "thu", "nhập", "nhap", "trả", "tra",
            "so", "sanh", "giua", "khac", "giong", "cai", "tot", "hon", "nen", "chon",
            "kem", "compare", "comparing", "comparison", "vs", "versus", "difference",
            "differences", "than", "better", "between", "higher", "lower"));

    private static final Pattern SALARY_PATTERN = Pattern.compile(
            "(?i)(?:salary|lương|luong|from|từ|tu|above|trên|tren|over|min(?:imum)?)\\D{0,12}(\\d{1,7})");

    private static final Set<String> GENERIC_LOCATIONS = Set.of(
            "remote", "vietnam", "toan cau", "global", "anywhere", "asia", "apac");

    private static final Map<String, String> LOCATION_ALIASES = Map.of(
            "hanoi", "hanoi",
            "hcm", "hochiminh",
            "tphcm", "hochiminh",
            "saigon", "hochiminh",
            "danang", "danang");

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
        if (message == null || message.isBlank()) {
            return List.of();
        }
        int size = Math.max(1, Math.min(maxJobs, 10));
        String rawLower = message.toLowerCase(Locale.ROOT);
        String normalized = ChatQueryAnalyzer.normalizeKey(message);

        boolean highestSalary = asksHighestSalary(rawLower) || asksHighestSalary(normalized);
        boolean lowestSalary = !highestSalary
                && (asksLowestSalary(rawLower) || asksLowestSalary(normalized));
        BigDecimal salaryMin = parseSalary(rawLower);
        if (salaryMin == null) {
            salaryMin = parseSalary(normalized);
        }
        RetrievalFilters filters = new RetrievalFilters(
                detectLocation(normalized),
                detectJobType(rawLower, normalized),
                salaryMin,
                highestSalary,
                lowestSalary
        );
        Sort sort = sortFor(filters);

        List<Job> explicitMatches = findExplicitlyMentionedJobs(normalized);
        LinkedHashMap<Long, Job> selected = new LinkedHashMap<>();
        for (Job job : explicitMatches) {
            if (selected.size() >= size) {
                break;
            }
            selected.put(job.getId(), job);
        }

        boolean comparison = ChatQueryAnalyzer.isComparison(message);
        if (comparison && explicitMatches.size() >= 2) {
            return selected.values().stream().map(this::toContext).toList();
        }

        if (comparison) {
            List<String> sides = ChatQueryAnalyzer.comparisonSides(message);
            if (sides.size() >= 2) {
                int perSide = Math.max(1, (size - selected.size()) / sides.size());
                for (String side : sides) {
                    if (selected.size() >= size) {
                        break;
                    }
                    int limit = Math.min(perSide, size - selected.size());
                    for (Job job : queryJobs(side, filters, limit, sort)) {
                        if (selected.size() >= size) {
                            break;
                        }
                        selected.putIfAbsent(job.getId(), job);
                    }
                }
            }
        }

        if (selected.size() < size) {
            int remaining = size - selected.size();
            for (Job job : queryJobs(normalized, filters, remaining, sort)) {
                if (selected.size() >= size) {
                    break;
                }
                selected.putIfAbsent(job.getId(), job);
            }
        }

        return selected.values().stream().map(this::toContext).toList();
    }

    private Sort sortFor(RetrievalFilters filters) {
        if (filters.highestSalary()) {
            return Sort.by(
                    Sort.Order.desc("salaryMax").nullsLast(),
                    Sort.Order.desc("salaryMin").nullsLast(),
                    Sort.Order.desc("id")
            );
        }
        if (filters.lowestSalary()) {
            return Sort.by(
                    Sort.Order.asc("salaryMin").nullsLast(),
                    Sort.Order.asc("salaryMax").nullsLast(),
                    Sort.Order.desc("id")
            );
        }
        return Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    }

    private List<Job> queryJobs(String queryText, RetrievalFilters filters, int limit, Sort sort) {
        int size = Math.max(1, limit);
        String key = ChatQueryAnalyzer.normalizeKey(queryText);
        List<Specification<Job>> specs = new ArrayList<>();
        specs.add(JobSpecifications.publiclyVisible(Instant.now()));
        List<String> matchedTerms = new ArrayList<>();

        List<Category> categories = categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc();
        for (Category category : categories) {
            if (matchesTerm(key, category.getName()) || matchesTerm(key, category.getSlug())) {
                specs.add(JobSpecifications.categorySlug(category.getSlug()));
                matchedTerms.add(ChatQueryAnalyzer.normalizeKey(category.getName()));
                matchedTerms.add(ChatQueryAnalyzer.normalizeKey(category.getSlug()));
                break;
            }
        }

        List<Tag> tags = tagRepository.findAllByActiveTrueOrderByNameAscIdAsc();
        List<Tag> matchedTags = tags.stream()
                .filter(tag -> matchesTerm(key, tag.getName()) || matchesTerm(key, tag.getSlug()))
                .toList();
        List<String> tagSlugs = matchedTags.stream().map(Tag::getSlug).distinct().toList();
        if (!tagSlugs.isEmpty()) {
            specs.add(JobSpecifications.tagSlugs(tagSlugs));
            matchedTags.forEach(tag -> {
                matchedTerms.add(ChatQueryAnalyzer.normalizeKey(tag.getName()));
                matchedTerms.add(ChatQueryAnalyzer.normalizeKey(tag.getSlug()));
            });
        }

        // Khi đã khớp tag/category thì không lọc thêm bằng từ khoá tự do,
        // tránh các từ đệm trong câu hỏi làm rỗng kết quả.
        if (matchedTerms.isEmpty()) {
            List<String> keywords = keywords(key, matchedTerms, filters.location());
            if (!keywords.isEmpty()) {
                specs.add(JobSpecifications.keywordAny(keywords));
            }
        }

        if (filters.jobType() != null) {
            specs.add(JobSpecifications.jobType(filters.jobType()));
        }
        if (filters.salaryMin() != null) {
            specs.add(JobSpecifications.salaryMin(filters.salaryMin()));
        }
        if (filters.location() != null) {
            specs.add(JobSpecifications.locationContains(filters.location()));
        }
        if (filters.highestSalary() || filters.lowestSalary()) {
            specs.add(JobSpecifications.hasSalary());
        }

        Pageable pageable = PageRequest.of(0, size, sort);
        return jobRepository.findAll(Specification.allOf(specs), pageable).getContent();
    }

    private List<Job> findExplicitlyMentionedJobs(String normalizedMessage) {
        if (normalizedMessage.isBlank() || normalizedMessage.length() < 4) {
            return List.of();
        }
        String padded = " " + normalizedMessage + " ";
        List<Job> publicJobs = jobRepository.findAll(
                JobSpecifications.publiclyVisible(Instant.now()),
                PageRequest.of(0, 200, Sort.by(Sort.Order.desc("id")))
        ).getContent();

        List<ExplicitCandidate> candidates = new ArrayList<>();
        for (Job job : publicJobs) {
            addCandidate(candidates, job, job.getTitle(), padded);
            if (job.getSlug() != null) {
                addCandidate(candidates, job, job.getSlug().replace('-', ' '), padded);
            }
            if (job.getHrProfile() != null) {
                addCandidate(candidates, job, job.getHrProfile().getCompanyName(), padded);
            }
        }
        if (candidates.isEmpty()) {
            return List.of();
        }

        // Ưu tiên phrase dài trước để title ngắn không match nhầm bên trong title dài.
        candidates.sort(Comparator.comparingInt(ExplicitCandidate::length).reversed()
                .thenComparingInt(ExplicitCandidate::position)
                .thenComparing(candidate -> candidate.job().getId()));
        List<ExplicitCandidate> accepted = new ArrayList<>();
        for (ExplicitCandidate candidate : candidates) {
            int start = candidate.position();
            int end = start + candidate.length();
            boolean overlaps = accepted.stream()
                    .anyMatch(existing -> start < existing.position() + existing.length()
                            && end > existing.position());
            if (!overlaps) {
                accepted.add(candidate);
            }
        }
        accepted.sort(Comparator.comparingInt(ExplicitCandidate::position)
                .thenComparing(candidate -> candidate.job().getId()));
        List<Job> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (ExplicitCandidate candidate : accepted) {
            if (seen.add(candidate.job().getId())) {
                result.add(candidate.job());
            }
        }
        return result;
    }

    private void addCandidate(List<ExplicitCandidate> candidates, Job job, String text, String paddedMessage) {
        if (text == null || text.isBlank()) {
            return;
        }
        String key = ChatQueryAnalyzer.normalizeKey(text);
        if (key.length() < 4) {
            return;
        }
        int index = paddedMessage.indexOf(" " + key + " ");
        if (index >= 0) {
            candidates.add(new ExplicitCandidate(job, index + 1, key.length()));
        }
    }

    private record ExplicitCandidate(Job job, int position, int length) {
    }

    private String detectLocation(String normalizedMessage) {
        if (normalizedMessage.isBlank()) {
            return null;
        }
        String best = null;
        int bestLength = 0;
        for (String location : jobRepository.findDistinctLocations()) {
            if (location == null || location.isBlank()) {
                continue;
            }
            String key = ChatQueryAnalyzer.normalizeKey(location);
            if (key.length() < 3 || GENERIC_LOCATIONS.contains(key)) {
                continue;
            }
            if (matchesLocation(normalizedMessage, key) && key.length() > bestLength) {
                best = location;
                bestLength = key.length();
            }
        }
        return best;
    }

    private boolean matchesLocation(String normalizedMessage, String locationKey) {
        if (ChatQueryAnalyzer.containsPhrase(normalizedMessage, locationKey)) {
            return true;
        }
        String compactLocation = locationKey.replace(" ", "");
        String compactMessage = normalizedMessage.replace(" ", "");
        for (Map.Entry<String, String> alias : LOCATION_ALIASES.entrySet()) {
            if (compactMessage.contains(alias.getKey())
                    && compactLocation.equals(alias.getValue())) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesTerm(String key, String term) {
        String termKey = ChatQueryAnalyzer.normalizeKey(term);
        if (termKey.isBlank() || termKey.length() < 2) {
            return false;
        }
        return ChatQueryAnalyzer.containsPhrase(key, termKey);
    }

    private List<String> keywords(String normalizedKey, List<String> matchedTerms, String location) {
        Set<String> excluded = new HashSet<>(matchedTerms);
        if (location != null && !location.isBlank()) {
            excluded.addAll(Arrays.asList(ChatQueryAnalyzer.normalizeKey(location).split("\\s+")));
        }
        return Arrays.stream(normalizedKey.split("\\s+"))
                .filter(token -> token.length() >= 2)
                .filter(token -> token.chars().anyMatch(Character::isLetter))
                .filter(token -> !STOPWORDS.contains(token))
                .filter(token -> !excluded.contains(token))
                .distinct()
                .limit(8)
                .toList();
    }

    /**
     * Lấy full public detail (mô tả/yêu cầu dài hơn + kênh liên hệ HR public) cho các job ID
     * được tham chiếu từ citations trong history. ID giả/không public bị bỏ qua.
     */
    @Transactional(readOnly = true)
    public List<JobContext> retrieveDetailedByIds(List<Long> ids, int maxJobs) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        int size = Math.max(1, Math.min(maxJobs, 5));
        List<JobContext> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Long id : ids) {
            if (id == null || !seen.add(id) || result.size() >= size) {
                continue;
            }
            jobRepository.findOne(Specification.allOf(
                            JobSpecifications.publiclyVisible(Instant.now()),
                            JobSpecifications.id(id)))
                    .ifPresent(job -> result.add(toContext(job, true)));
        }
        return result;
    }

    /** Fallback khi history không có citations: tìm job public được nhắc tên trong câu trả lời cũ. */
    @Transactional(readOnly = true)
    public List<JobContext> retrieveDetailedFromText(String text, int maxJobs) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = ChatQueryAnalyzer.normalizeKey(text);
        return findExplicitlyMentionedJobs(normalized).stream()
                .limit(Math.max(1, Math.min(maxJobs, 5)))
                .map(job -> toContext(job, true))
                .toList();
    }

    private JobContext toContext(Job job) {
        return toContext(job, false);
    }

    private JobContext toContext(Job job, boolean detailed) {
        List<String> tags = job.getJobTags().stream()
                .map(JobTag::getTag)
                .map(Tag::getName)
                .toList();
        List<ContactInfo> contacts = detailed && job.getHrProfile() != null
                ? job.getHrProfile().getContacts().stream()
                        .sorted(Comparator.comparing(HrProfileContact::getId))
                        .map(contact -> new ContactInfo(contact.getChannel(), contact.getValue()))
                        .toList()
                : List.of();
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
                truncate(job.getDescription(), detailed ? 2000 : 700),
                truncate(job.getRequirements(), detailed ? 1500 : 500),
                job.getExpiresAt(),
                "/jobs/" + job.getSlug() + "-" + job.getId(),
                contacts
        );
    }

    private String detectJobType(String rawLower, String normalized) {
        if (containsAny(rawLower, "full-time", "fulltime", "toàn thời gian")
                || containsAny(normalized, "full time", "fulltime", "toan thoi gian")) {
            return "fulltime";
        }
        if (containsAny(rawLower, "part-time", "parttime", "bán thời gian")
                || containsAny(normalized, "part time", "parttime", "ban thoi gian")) {
            return "parttime";
        }
        if (containsAny(rawLower, "freelance")) {
            return "freelance";
        }
        if (containsAny(rawLower, "contract", "hợp đồng")
                || containsAny(normalized, "contract", "hop dong")) {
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
                "cao hơn", "cao hon", "lớn hơn", "lon hon",
                "highest", "maximum", "max salary", "top salary", "top paying", "top-paying",
                "best paying", "best-paid", "highest-paid", "highest pay",
                "higher", "better pay", "more pay");
    }

    private boolean asksLowestSalary(String lower) {
        if (!hasSalaryContext(lower)) {
            return false;
        }
        return containsAny(lower,
                "thấp nhất", "thap nhat", "nhỏ nhất", "nho nhat",
                "thấp hơn", "thap hon", "nhỏ hơn", "nho hon",
                "lowest", "minimum", "min salary", "lower", "lower pay", "less pay");
    }

    private boolean hasSalaryContext(String lower) {
        return containsAny(lower, "lương", "luong", "salary", "pay", "thu nhập", "thu nhap", "trả", "tra");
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

    private record RetrievalFilters(
            String location,
            String jobType,
            BigDecimal salaryMin,
            boolean highestSalary,
            boolean lowestSalary
    ) {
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
            String url,
            List<ContactInfo> contacts
    ) {
        public JobContext(Long id, String title, String slug, String company, String category,
                          String jobType, String location, String timezone,
                          BigDecimal salaryMin, BigDecimal salaryMax, String currency,
                          List<String> tags, String description, String requirements,
                          Instant expiresAt, String url) {
            this(id, title, slug, company, category, jobType, location, timezone,
                    salaryMin, salaryMax, currency, tags, description, requirements,
                    expiresAt, url, List.of());
        }
    }
}
