package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.chat.ChatQueryPlan.GroupBy;
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.Kind;
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.SortMode;
import com.remotejobplatform.jobservice.dto.CompanyResponse;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;
import com.remotejobplatform.jobservice.entity.Category;
import com.remotejobplatform.jobservice.entity.Tag;
import com.remotejobplatform.jobservice.repository.CategoryRepository;
import com.remotejobplatform.jobservice.repository.TagRepository;
import com.remotejobplatform.jobservice.service.CompanyService;
import com.remotejobplatform.jobservice.service.PublicJobQueryService;

/**
 * Phân tích câu hỏi thành plan truy vấn deterministic: multi-filter (category/tag,
 * company, job type, lương, địa điểm), sort, count/stats và detail.
 */
@Component
public class ChatQueryPlanner {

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
            "differences", "than", "better", "between", "higher", "lower",
            // count / stats / detail / sort tokens
            "thong", "ke", "stats", "statistics", "stat", "phan", "bo", "breakdown",
            "theo", "cong", "ty", "doanh", "nghiep", "tung", "each", "group", "grouped",
            "hinh", "thuc", "loai", "danh", "muc", "category", "categories",
            "location", "thanh", "pho", "city", "employment", "type", "by",
            "count", "dem", "tong", "cong", "chi", "tiet", "detail", "details",
            "information", "tin", "lien", "he", "contact", "contacts", "yeu", "cau",
            "requirement", "requirements", "description", "mo", "ta", "xem",
            "gioi", "thieu", "dieu", "kien", "han", "nop", "deadline", "apply",
            "sort", "sap", "xep", "newest", "latest", "recent", "oldest", "cu",
            "descending", "ascending", "giam", "dan", "tang",
            "first", "top", "dau", "tien", "ordinal", "number", "many", "may",
            "full", "time", "fulltime", "part", "parttime", "toan", "thoi", "gian",
            "ban", "freelance", "contract", "hop", "dong", "internship",
            "it", "jobs", "opening", "openings", "role", "roles", "vacancy", "vacancies",
            "give", "tell", "provide", "get", "want", "would", "like", "know", "see", "help",
            "overview", "summary", "summarize", "statistic", "quan"));

    private static final Pattern LIMIT_PATTERN = Pattern.compile(
            "(?:^| )(?:(?:top|first|show|find|tim|liet ke|ke ra|cho toi)\\s+)?"
                    + "(\\d{1,2})\\s+(?:jobs?|viec(?: lam)?|vi tri|tin(?: tuyen dung)?)(?= |$)");

    private static final String WB_START = "(?<![\\p{L}])";
    private static final String WB_END = "(?![\\p{L}])";
    private static final String AMOUNT = "(\\d{1,3}(?:[.,]\\d{3})+|\\d{1,7})";

    private static final Pattern RANGE_AFTER_SALARY = Pattern.compile(
            "(?i)" + WB_START + "(?:lương|luong|salary|pay|thu nhập|thu nhap)" + WB_END
                    + "\\D{0,12}?" + AMOUNT
                    + "\\s*(?:đến|den|to|and|và|va|-|–|—)\\s*" + AMOUNT);

    private static final Pattern RANGE_FROM_TO = Pattern.compile(
            "(?i)" + WB_START + "(?:từ|tu|from|between|khoảng|khoang)" + WB_END
                    + "\\s*" + AMOUNT
                    + "\\s*(?:đến|den|to|and|và|va|-|–|—)\\s*" + AMOUNT);

    private static final Pattern SALARY_MAX_PATTERN = Pattern.compile(
            "(?i)" + WB_START
                    + "(?:tối đa|toi da|không quá|khong qua|less than|up to|maximum|max|dưới|duoi|under|below)"
                    + WB_END + "\\D{0,12}?" + AMOUNT);

    private static final Pattern SALARY_MIN_PATTERN = Pattern.compile(
            "(?i)" + WB_START
                    + "(?:lương\\s+từ|luong\\s+tu|tối thiểu|toi thieu|ít nhất|it nhat|at least"
                    + "|minimum|min|from|từ|tu|above|trên|tren|over)"
                    + WB_END + "\\D{0,12}?" + AMOUNT);

    private static final Pattern BARE_SALARY_PATTERN = Pattern.compile(
            "(?i)" + WB_START + "(?:salary|lương|luong|pay|thu nhập|thu nhap)" + WB_END
                    + "\\D{0,12}?" + AMOUNT);

    private static final Set<String> GENERIC_LOCATIONS = Set.of(
            "remote", "remote 100", "100 remote", "vietnam", "viet nam", "toan cau",
            "global", "anywhere", "asia", "apac");

    private static final Map<String, String> LOCATION_ALIASES = Map.of(
            "hanoi", "hanoi",
            "hcm", "hochiminh",
            "tphcm", "hochiminh",
            "saigon", "hochiminh",
            "danang", "danang");

    private final CategoryRepository categoryRepository;
    private final TagRepository tagRepository;
    private final CompanyService companyService;
    private final PublicJobQueryService publicJobQueryService;

    public ChatQueryPlanner(CategoryRepository categoryRepository,
                            TagRepository tagRepository,
                            CompanyService companyService,
                            PublicJobQueryService publicJobQueryService) {
        this.categoryRepository = categoryRepository;
        this.tagRepository = tagRepository;
        this.companyService = companyService;
        this.publicJobQueryService = publicJobQueryService;
    }

    @Transactional(readOnly = true)
    public ChatQueryPlan plan(String message, int maxJobs) {
        if (message == null || message.isBlank()) {
            return emptyPlan(maxJobs);
        }
        String rawLower = message.toLowerCase(Locale.ROOT);
        String normalized = ChatQueryAnalyzer.normalizeKey(message);
        String padded = " " + normalized + " ";
        int cap = Math.max(1, Math.min(maxJobs <= 0 ? 5 : maxJobs, 10));
        int limit = resolveLimit(padded, cap);

        Kind kind = Kind.SEARCH;
        GroupBy groupBy = GroupBy.OVERVIEW;
        if (isStatsQuery(padded)) {
            kind = Kind.STATS;
            groupBy = detectGroupBy(padded);
        } else if (isCountQuery(padded)) {
            kind = Kind.COUNT;
        }
        boolean detailRequested = kind == Kind.SEARCH && isDetailRequest(padded)
                && !ChatQueryAnalyzer.isComparison(message);

        SalaryRange salary = parseSalary(rawLower, normalized);
        String jobType = detectJobType(normalized);
        CompanyResponse company = detectCompany(normalized);
        Category category = detectCategory(normalized);
        List<Tag> matchedTags = detectTags(normalized);
        String location = detectLocation(normalized);
        SortMode sortMode = resolveSortMode(rawLower, normalized);

        List<String> matchedTerms = new ArrayList<>();
        if (category != null) {
            matchedTerms.add(ChatQueryAnalyzer.normalizeKey(category.getName()));
            matchedTerms.add(ChatQueryAnalyzer.normalizeKey(category.getSlug()));
        }
        for (Tag tag : matchedTags) {
            matchedTerms.add(ChatQueryAnalyzer.normalizeKey(tag.getName()));
            matchedTerms.add(ChatQueryAnalyzer.normalizeKey(tag.getSlug()));
        }

        Set<String> excluded = new HashSet<>(matchedTerms);
        if (company != null) {
            addTokens(excluded, company.name());
            addTokens(excluded, company.slug().replace('-', ' '));
        }
        if (location != null) {
            addTokens(excluded, location);
        }
        List<String> keywords = matchedTerms.isEmpty() ? keywords(normalized, excluded) : List.of();
        if (kind == Kind.STATS && matchedTerms.isEmpty() && keywords.isEmpty()) {
            // Keywords đã bị loại bởi stopword; vẫn có thể còn nhóm từ chưa nhận diện.
            keywords = List.of();
        }

        String sort = switch (sortMode) {
            case SALARY_DESC -> "salary_desc";
            case SALARY_ASC -> "salary_asc";
            case NEWEST -> "newest";
        };
        boolean salaryRequired = sortMode != SortMode.NEWEST;
        BigDecimal salaryMin = salary == null ? null : salary.min();
        BigDecimal salaryMax = salary == null ? null : salary.max();

        JobSearchCriteria criteria = new JobSearchCriteria(
                null,
                category == null ? null : category.getSlug(),
                matchedTags.stream().map(Tag::getSlug).distinct().toList(),
                jobType,
                salaryMin,
                salaryMax,
                location,
                null,
                company == null ? null : company.slug(),
                sort,
                keywords,
                salaryRequired
        );

        return new ChatQueryPlan(
                kind,
                criteria,
                limit,
                groupBy,
                sortMode,
                detailRequested,
                ChatQueryAnalyzer.isComparison(message),
                company == null ? null : company.name(),
                category == null ? null : category.getName(),
                matchedTags.stream().map(Tag::getName).distinct().toList(),
                jobType,
                location,
                salaryMin,
                salaryMax
        );
    }

    /**
     * Plan cho một vế của câu so sánh: giữ term (category/tag/keyword) của vế đó
     * nhưng dùng filter/sort chung của cả câu hỏi (lương, địa điểm, hình thức, company).
     */
    public ChatQueryPlan planSide(String side, ChatQueryPlan base) {
        if (side == null || side.isBlank()) {
            return base;
        }
        ChatQueryPlan parsed = plan(side, base.limit());
        JobSearchCriteria b = base.criteria();
        JobSearchCriteria s = parsed.criteria();
        boolean sideHasTerms = hasText(s.category())
                || (s.tags() != null && !s.tags().isEmpty())
                || (s.keywords() != null && !s.keywords().isEmpty())
                || hasText(s.q());

        String category = sideHasTerms ? s.category() : b.category();
        List<String> tags = sideHasTerms && s.tags() != null ? s.tags() : b.tags();
        List<String> keywords = sideHasTerms && s.keywords() != null ? s.keywords() : b.keywords();
        String q = sideHasTerms ? s.q() : b.q();
        String companySlug = b.companySlug() != null ? b.companySlug() : s.companySlug();
        String jobType = b.jobType() != null ? b.jobType() : s.jobType();
        BigDecimal salaryMin = b.salaryMin() != null ? b.salaryMin() : s.salaryMin();
        BigDecimal salaryMax = b.salaryMax() != null ? b.salaryMax() : s.salaryMax();
        String location = b.location() != null ? b.location() : s.location();
        boolean salaryRequired = b.salaryRequired() || s.salaryRequired();
        SortMode sortMode = base.sortMode() != SortMode.NEWEST ? base.sortMode() : parsed.sortMode();
        String sort = switch (sortMode) {
            case SALARY_DESC -> "salary_desc";
            case SALARY_ASC -> "salary_asc";
            case NEWEST -> "newest";
        };

        JobSearchCriteria merged = new JobSearchCriteria(
                q,
                category,
                tags == null ? List.of() : tags,
                jobType,
                salaryMin,
                salaryMax,
                location,
                null,
                companySlug,
                sort,
                keywords == null ? List.of() : keywords,
                salaryRequired
        );
        return new ChatQueryPlan(
                Kind.SEARCH,
                merged,
                base.limit(),
                GroupBy.OVERVIEW,
                sortMode,
                false,
                false,
                base.companyName() != null ? base.companyName() : parsed.companyName(),
                sideHasTerms ? parsed.categoryName() : base.categoryName(),
                sideHasTerms ? parsed.tagNames() : base.tagNames(),
                jobType,
                location,
                salaryMin,
                salaryMax
        );
    }

    @Transactional(readOnly = true)
    public String resolveCompanySlug(String value) {
        if (!hasText(value)) {
            return null;
        }
        String key = ChatQueryAnalyzer.normalizeKey(value);
        if (key.isBlank()) {
            return null;
        }
        for (CompanyResponse company : companyService.listCompanies()) {
            if (key.equals(ChatQueryAnalyzer.normalizeKey(company.name()))
                    || key.equals(ChatQueryAnalyzer.normalizeKey(company.slug().replace('-', ' ')))) {
                return company.slug();
            }
        }
        return null;
    }

    @Transactional(readOnly = true)
    public String resolveCategorySlug(String value) {
        if (!hasText(value)) {
            return null;
        }
        String key = ChatQueryAnalyzer.normalizeKey(value);
        if (key.isBlank()) {
            return null;
        }
        for (Category category : categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc()) {
            if (key.equals(ChatQueryAnalyzer.normalizeKey(category.getName()))
                    || key.equals(ChatQueryAnalyzer.normalizeKey(category.getSlug().replace('-', ' ')))) {
                return category.getSlug();
            }
        }
        return null;
    }

    @Transactional(readOnly = true)
    public List<String> resolveTagSlugs(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<Tag> tags = tagRepository.findAllByActiveTrueOrderByNameAscIdAsc();
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (!hasText(value)) {
                continue;
            }
            String key = ChatQueryAnalyzer.normalizeKey(value);
            if (key.isBlank()) {
                continue;
            }
            for (Tag tag : tags) {
                boolean nameMatch = key.equals(ChatQueryAnalyzer.normalizeKey(tag.getName()));
                boolean slugMatch = key.equals(ChatQueryAnalyzer.normalizeKey(tag.getSlug().replace('-', ' ')));
                if ((nameMatch || slugMatch) && !result.contains(tag.getSlug())) {
                    result.add(tag.getSlug());
                }
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public String resolveLocation(String value) {
        if (!hasText(value)) {
            return null;
        }
        return detectLocation(ChatQueryAnalyzer.normalizeKey(value));
    }

    public static boolean isGenericLocation(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String key = ChatQueryAnalyzer.normalizeKey(value);
        return key.isBlank() || GENERIC_LOCATIONS.contains(key);
    }

    public static List<String> keywordsFromText(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String key = ChatQueryAnalyzer.normalizeKey(text);
        return Arrays.stream(key.split("\\s+"))
                .filter(token -> token.length() >= 2)
                .filter(token -> token.chars().anyMatch(Character::isLetter))
                .filter(token -> !STOPWORDS.contains(token))
                .distinct()
                .limit(8)
                .toList();
    }

    public static ChatQueryPlan emptyPlan(int maxJobs) {
        int limit = Math.max(1, Math.min(maxJobs <= 0 ? 5 : maxJobs, 10));
        return new ChatQueryPlan(
                Kind.SEARCH,
                emptyCriteria(),
                limit,
                GroupBy.OVERVIEW,
                SortMode.NEWEST,
                false,
                false,
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null
        );
    }

    public static JobSearchCriteria emptyCriteria() {
        return new JobSearchCriteria(
                null, null, List.of(), null, null, null, null, null, null, "newest", List.of(), false);
    }

    private Category detectCategory(String normalized) {
        for (Category category : categoryRepository.findAllByActiveTrueOrderBySortOrderAscIdAsc()) {
            if (matchesTerm(normalized, category.getName()) || matchesTerm(normalized, category.getSlug())) {
                return category;
            }
        }
        return null;
    }

    private List<Tag> detectTags(String normalized) {
        List<Tag> tags = tagRepository.findAllByActiveTrueOrderByNameAscIdAsc();
        return tags.stream()
                .filter(tag -> matchesTerm(normalized, tag.getName()) || matchesTerm(normalized, tag.getSlug()))
                .toList();
    }

    private CompanyResponse detectCompany(String normalized) {
        CompanyResponse best = null;
        int bestLength = 0;
        for (CompanyResponse company : companyService.listCompanies()) {
            String nameKey = ChatQueryAnalyzer.normalizeKey(company.name());
            String slugKey = ChatQueryAnalyzer.normalizeKey(company.slug().replace('-', ' '));
            if ((!nameKey.isBlank() && ChatQueryAnalyzer.containsPhrase(normalized, nameKey)
                    && nameKey.length() > bestLength)
                    || (!slugKey.isBlank() && ChatQueryAnalyzer.containsPhrase(normalized, slugKey)
                    && slugKey.length() > bestLength)) {
                best = company;
                bestLength = Math.max(nameKey.length(), slugKey.length());
            }
        }
        return best;
    }

    private String detectLocation(String normalizedMessage) {
        if (normalizedMessage.isBlank()) {
            return null;
        }
        String best = null;
        int bestLength = 0;
        for (String location : publicJobQueryService.findDistinctPublicLocations()) {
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

    private String detectJobType(String normalized) {
        if (ChatQueryAnalyzer.containsPhrase(normalized, "full time")
                || ChatQueryAnalyzer.containsPhrase(normalized, "fulltime")
                || ChatQueryAnalyzer.containsPhrase(normalized, "toan thoi gian")) {
            return "fulltime";
        }
        if (ChatQueryAnalyzer.containsPhrase(normalized, "part time")
                || ChatQueryAnalyzer.containsPhrase(normalized, "parttime")
                || ChatQueryAnalyzer.containsPhrase(normalized, "ban thoi gian")) {
            return "parttime";
        }
        if (ChatQueryAnalyzer.containsPhrase(normalized, "freelance")) {
            return "freelance";
        }
        if (ChatQueryAnalyzer.containsPhrase(normalized, "contract")
                || ChatQueryAnalyzer.containsPhrase(normalized, "hop dong")) {
            return "contract";
        }
        return null;
    }

    private SortMode resolveSortMode(String rawLower, String normalized) {
        if (asksHighestSalary(rawLower) || asksHighestSalary(normalized)) {
            return SortMode.SALARY_DESC;
        }
        if (asksLowestSalary(rawLower) || asksLowestSalary(normalized)) {
            return SortMode.SALARY_ASC;
        }
        return SortMode.NEWEST;
    }

    private boolean asksHighestSalary(String lower) {
        if (!hasSalaryContext(lower)) {
            return false;
        }
        return containsAny(lower,
                "cao nhất", "cao nhat", "lớn nhất", "lon nhat",
                "cao hơn", "cao hon", "lớn hơn", "lon hon",
                "giảm dần", "giam dan", "descending",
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
                "tăng dần", "tang dan", "ascending",
                "lowest", "minimum", "min salary", "lower", "lower pay", "less pay");
    }

    private boolean hasSalaryContext(String lower) {
        return containsAny(lower, "lương", "luong", "salary", "pay", "thu nhập", "thu nhap", "trả", "tra");
    }

    private boolean hasSalaryFilterContext(String lower) {
        return containsAny(lower,
                "lương", "luong", "salary", "pay", "thu nhập", "thu nhap",
                "usd", "vnd", "eur", "sgd", "jpy", "gbp");
    }

    private SalaryRange parseSalary(String rawLower, String normalized) {
        if (!hasSalaryFilterContext(rawLower) && !hasSalaryFilterContext(normalized)) {
            return null;
        }
        SalaryRange range = matchRange(RANGE_AFTER_SALARY, rawLower);
        if (range == null) {
            range = matchRange(RANGE_AFTER_SALARY, normalized);
        }
        if (range == null) {
            range = matchRange(RANGE_FROM_TO, rawLower);
        }
        if (range == null) {
            range = matchRange(RANGE_FROM_TO, normalized);
        }
        if (range != null) {
            return range;
        }

        BigDecimal max = matchAmount(SALARY_MAX_PATTERN, rawLower);
        if (max == null) {
            max = matchAmount(SALARY_MAX_PATTERN, normalized);
        }
        BigDecimal min = matchAmount(SALARY_MIN_PATTERN, rawLower);
        if (min == null) {
            min = matchAmount(SALARY_MIN_PATTERN, normalized);
        }
        if (min == null && max == null) {
            BigDecimal bare = matchAmount(BARE_SALARY_PATTERN, rawLower);
            if (bare == null) {
                bare = matchAmount(BARE_SALARY_PATTERN, normalized);
            }
            if (bare != null) {
                min = bare;
            }
        }
        if (min == null && max == null) {
            return null;
        }
        return new SalaryRange(min, max);
    }

    private SalaryRange matchRange(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        BigDecimal first = parseAmount(matcher.group(1));
        BigDecimal second = parseAmount(matcher.group(2));
        if (first == null || second == null) {
            return null;
        }
        return first.compareTo(second) <= 0
                ? new SalaryRange(first, second)
                : new SalaryRange(second, first);
    }

    private BigDecimal matchAmount(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        return parseAmount(matcher.group(1));
    }

    private BigDecimal parseAmount(String raw) {
        try {
            BigDecimal value = new BigDecimal(raw.replace(".", "").replace(",", ""));
            return value.compareTo(BigDecimal.ZERO) > 0 ? value : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private int resolveLimit(String paddedNormalized, int cap) {
        Matcher matcher = LIMIT_PATTERN.matcher(paddedNormalized);
        if (matcher.find()) {
            try {
                int requested = Integer.parseInt(matcher.group(1));
                if (requested > 0) {
                    return Math.max(1, Math.min(requested, cap));
                }
            } catch (NumberFormatException ignored) {
                // dùng cap mặc định
            }
        }
        return cap;
    }

    private boolean isStatsQuery(String padded) {
        return containsAny(padded,
                " thong ke ", " stats ", " statistics ", " stat ", " phan bo ", " breakdown ",
                " so luong theo ", " count by ", " group by ", " theo cong ty ",
                " theo tung cong ty ", " by company ", " moi cong ty ", " each company ",
                " theo hinh thuc ", " theo loai hinh ", " by job type ", " by employment ",
                " theo danh muc ", " by category ", " theo dia diem ", " by location ");
    }

    private boolean isCountQuery(String padded) {
        return containsAny(padded,
                " bao nhieu ", " how many ", " number of ", " count ", " co may ",
                " may job ", " may viec ", " may vi tri ", " may tin ",
                " dem so ", " dem job ", " dem viec ", " tong so job", " tong so viec",
                " tong cong ", " jobs count ");
    }

    private boolean isDetailRequest(String padded) {
        return containsAny(padded,
                " chi tiet ", " thong tin ", " mo ta ", " yeu cau ", " lien he ",
                " contact ", " contacts ", " detail ", " details ", " information ",
                " requirement ", " requirements ", " description ", " gioi thieu ",
                " dieu kien ", " han nop ", " deadline ", " apply ", " ung tuyen ",
                " xem job ");
    }

    private GroupBy detectGroupBy(String padded) {
        if (containsAny(padded, " cong ty ", " company ", " companies ", " doanh nghiep ",
                " tung cong ty ")) {
            return GroupBy.COMPANY;
        }
        if (containsAny(padded, " hinh thuc ", " loai hinh ", " job type ",
                " employment type ", " by type ")) {
            return GroupBy.JOB_TYPE;
        }
        if (containsAny(padded, " danh muc ", " category ", " categories ", " nganh ")) {
            return GroupBy.CATEGORY;
        }
        if (containsAny(padded, " dia diem ", " location ", " thanh pho ", " city ")) {
            return GroupBy.LOCATION;
        }
        return GroupBy.OVERVIEW;
    }

    private List<String> keywords(String normalizedKey, Set<String> excluded) {
        return Arrays.stream(normalizedKey.split("\\s+"))
                .filter(token -> token.length() >= 2)
                .filter(token -> token.chars().anyMatch(Character::isLetter))
                .filter(token -> !STOPWORDS.contains(token))
                .filter(token -> !excluded.contains(token))
                .distinct()
                .limit(8)
                .toList();
    }

    private void addTokens(Set<String> set, String text) {
        String key = ChatQueryAnalyzer.normalizeKey(text);
        if (key.isBlank()) {
            return;
        }
        set.add(key);
        for (String token : key.split("\\s+")) {
            set.add(token);
        }
    }

    private boolean containsAny(String lower, String... phrases) {
        for (String phrase : phrases) {
            if (lower.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record SalaryRange(BigDecimal min, BigDecimal max) {
    }
}
