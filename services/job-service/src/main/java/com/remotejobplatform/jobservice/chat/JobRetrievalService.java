package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.chat.ChatQueryPlan.GroupBy;
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.Kind;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.RelaxedFilter;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.SalaryStats;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.StatsSection;
import com.remotejobplatform.jobservice.dto.ContactInfo;
import com.remotejobplatform.jobservice.dto.JobDetailResponse;
import com.remotejobplatform.jobservice.dto.JobListItemResponse;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.service.PublicJobQueryService;

/**
 * Truy vấn job công khai cho chatbot. Mọi truy vấn/đếm/thống kê/chi tiết đều đi qua
 * {@link PublicJobQueryService} theo plan deterministic từ {@link ChatQueryPlanner}.
 */
@Service
public class JobRetrievalService {

    private static final int EXPLICIT_MATCH_SCAN = 200;
    private static final int STATS_PAGE_SIZE = 200;
    private static final int STATS_MAX_PAGES = 25;
    private static final List<RelaxedFilter> RELAXATION_ORDER = List.of(
            RelaxedFilter.LOCATION,
            RelaxedFilter.SALARY,
            RelaxedFilter.COMPANY,
            RelaxedFilter.JOB_TYPE);
    private static final Set<String> SUPPORTED_JOB_TYPES = Set.of(
            "fulltime", "parttime", "freelance", "contract");

    private final PublicJobQueryService publicJobQueryService;
    private final ChatQueryPlanner queryPlanner;
    private final ChatPromptBuilder promptBuilder = new ChatPromptBuilder();

    public JobRetrievalService(PublicJobQueryService publicJobQueryService,
                               ChatQueryPlanner queryPlanner) {
        this.publicJobQueryService = publicJobQueryService;
        this.queryPlanner = queryPlanner;
    }

    @Transactional(readOnly = true)
    public List<JobContext> retrieve(String message, int maxJobs) {
        return retrieveOutcome(message, maxJobs).jobs();
    }

    @Transactional(readOnly = true)
    public RetrievalOutcome retrieveOutcome(String message, int maxJobs) {
        if (message == null || message.isBlank()) {
            return RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(maxJobs), List.of());
        }
        ChatQueryPlan plan = queryPlanner.plan(message, maxJobs);
        if (plan.kind() == Kind.COUNT) {
            return retrieveCount(plan);
        }
        if (plan.kind() == Kind.STATS) {
            return retrieveStats(plan);
        }

        String normalized = ChatQueryAnalyzer.normalizeKey(message);
        List<JobDetailResponse> explicit = findExplicitlyMentionedJobs(normalized);
        boolean comparison = ChatQueryAnalyzer.isComparison(message);
        if (comparison && explicit.size() >= 2) {
            List<JobContext> jobs = explicit.stream()
                    .map(detail -> toContext(detail, false))
                    .toList();
            return RetrievalOutcome.search(plan, jobs);
        }
        if (plan.detailRequested() && !explicit.isEmpty()) {
            List<JobContext> jobs = explicit.stream()
                    .limit(plan.limit())
                    .map(detail -> toContext(detail, true))
                    .toList();
            return RetrievalOutcome.detail(plan, jobs);
        }

        LinkedHashMap<Long, JobDetailResponse> selected = new LinkedHashMap<>();
        for (JobDetailResponse detail : explicit) {
            if (selected.size() >= plan.limit()) {
                break;
            }
            selected.put(detail.id(), detail);
        }

        if (comparison) {
            List<String> sides = ChatQueryAnalyzer.comparisonSides(message);
            if (sides.size() >= 2) {
                int perSide = Math.max(1, (plan.limit() - selected.size()) / sides.size());
                for (String side : sides) {
                    if (selected.size() >= plan.limit()) {
                        break;
                    }
                    ChatQueryPlan sidePlan = queryPlanner.planSide(side, plan);
                    int sideLimit = Math.min(perSide, plan.limit() - selected.size());
                    if (sideLimit <= 0) {
                        break;
                    }
                    List<Long> sideIds = publicJobQueryService
                            .search(sidePlan.criteria(), 1, sideLimit)
                            .items()
                            .stream()
                            .map(JobListItemResponse::id)
                            .toList();
                    for (JobDetailResponse detail : publicJobQueryService.findPublicDetailsByIds(sideIds)) {
                        if (selected.size() >= plan.limit()) {
                            break;
                        }
                        selected.putIfAbsent(detail.id(), detail);
                    }
                }
            }
        }

        if (selected.size() < plan.limit()) {
            int remaining = plan.limit() - selected.size();
            List<Long> ids = publicJobQueryService
                    .search(plan.criteria(), 1, remaining)
                    .items()
                    .stream()
                    .map(JobListItemResponse::id)
                    .toList();
            for (JobDetailResponse detail : publicJobQueryService.findPublicDetailsByIds(ids)) {
                if (selected.size() >= plan.limit()) {
                    break;
                }
                selected.putIfAbsent(detail.id(), detail);
            }
        }

        List<JobContext> jobs = selected.values().stream()
                .map(detail -> toContext(detail, false))
                .toList();
        if (jobs.isEmpty()
                && !comparison
                && !plan.detailRequested()
                && !isUnsupportedJobType(plan.criteria().jobType())) {
            RetrievalOutcome relaxed = retrieveWithRelaxation(plan);
            if (relaxed != null) {
                return relaxed;
            }
        }
        if (plan.detailRequested() && jobs.size() == 1) {
            JobContext match = jobs.getFirst();
            JobDetailResponse detail = publicJobQueryService.findPublicDetailById(match.id()).orElse(null);
            if (detail != null) {
                return RetrievalOutcome.detail(plan, List.of(toContext(detail, true)));
            }
        }
        return RetrievalOutcome.search(plan, jobs);
    }

    private RetrievalOutcome retrieveWithRelaxation(ChatQueryPlan plan) {
        JobSearchCriteria current = plan.criteria();
        List<RelaxedFilter> relaxed = new ArrayList<>();
        for (RelaxedFilter filter : RELAXATION_ORDER) {
            if (!hasFilter(current, filter)) {
                continue;
            }
            current = withoutFilter(current, filter);
            relaxed.add(filter);
            long total = publicJobQueryService.count(current);
            if (total <= 0) {
                continue;
            }
            List<Long> ids = publicJobQueryService
                    .search(current, 1, plan.limit())
                    .items()
                    .stream()
                    .map(JobListItemResponse::id)
                    .toList();
            List<JobContext> jobs = publicJobQueryService.findPublicDetailsByIds(ids).stream()
                    .map(detail -> toContext(detail, false))
                    .toList();
            return new RetrievalOutcome(
                    RetrievalOutcome.Kind.SEARCH,
                    jobs,
                    total,
                    List.of(),
                    plan,
                    List.of(),
                    relaxed);
        }
        return null;
    }

    private boolean isUnsupportedJobType(String jobType) {
        if (jobType == null || jobType.isBlank()) {
            return false;
        }
        return !SUPPORTED_JOB_TYPES.contains(jobType.trim().toLowerCase(Locale.ROOT));
    }

    private boolean hasFilter(JobSearchCriteria criteria, RelaxedFilter filter) {
        return switch (filter) {
            case LOCATION -> hasText(criteria.location());
            case SALARY -> criteria.salaryMin() != null
                    || criteria.salaryMax() != null
                    || hasText(criteria.currency());
            case COMPANY -> hasText(criteria.companySlug());
            case JOB_TYPE -> hasText(criteria.jobType());
        };
    }

    private JobSearchCriteria withoutFilter(JobSearchCriteria criteria, RelaxedFilter filter) {
        return switch (filter) {
            case LOCATION -> new JobSearchCriteria(
                    criteria.q(), criteria.category(), criteria.tags(), criteria.jobType(),
                    criteria.salaryMin(), criteria.salaryMax(), null, criteria.timezone(),
                    criteria.companySlug(), criteria.sort(), criteria.keywords(),
                    criteria.salaryRequired(), criteria.currency());
            case SALARY -> new JobSearchCriteria(
                    criteria.q(), criteria.category(), criteria.tags(), criteria.jobType(),
                    null, null, criteria.location(), criteria.timezone(),
                    criteria.companySlug(), criteria.sort(), criteria.keywords(),
                    criteria.salaryRequired(), null);
            case COMPANY -> new JobSearchCriteria(
                    criteria.q(), criteria.category(), criteria.tags(), criteria.jobType(),
                    criteria.salaryMin(), criteria.salaryMax(), criteria.location(),
                    criteria.timezone(), null, criteria.sort(), criteria.keywords(),
                    criteria.salaryRequired(), criteria.currency());
            case JOB_TYPE -> new JobSearchCriteria(
                    criteria.q(), criteria.category(), criteria.tags(), null,
                    criteria.salaryMin(), criteria.salaryMax(), criteria.location(),
                    criteria.timezone(), criteria.companySlug(), criteria.sort(),
                    criteria.keywords(), criteria.salaryRequired(), criteria.currency());
        };
    }

    /**
     * Thực thi plan do tool/structured args tạo ra: search/count/stats trực tiếp qua
     * PublicJobQueryService, không qua bước exact title/follow-up của luồng chat RAG.
     */
    @Transactional(readOnly = true)
    public RetrievalOutcome executeToolPlan(ChatQueryPlan plan) {
        if (plan.kind() == Kind.COUNT) {
            return retrieveCount(plan);
        }
        if (plan.kind() == Kind.STATS) {
            return retrieveStats(plan);
        }
        long total = publicJobQueryService.count(plan.criteria());
        List<Long> ids = publicJobQueryService
                .search(plan.criteria(), 1, plan.limit())
                .items()
                .stream()
                .map(JobListItemResponse::id)
                .toList();
        List<JobContext> jobs = publicJobQueryService.findPublicDetailsByIds(ids).stream()
                .map(detail -> toContext(detail, false))
                .toList();
        return new RetrievalOutcome(RetrievalOutcome.Kind.SEARCH, jobs, total, List.of(), plan);
    }

    /** Chi tiết job public (full description/requirements + public HR contacts) cho tool get_job_detail. */
    @Transactional(readOnly = true)
    public RetrievalOutcome findPublicDetailForTool(String idOrSlug) {
        List<JobContext> jobs = publicJobQueryService.findPublicDetail(idOrSlug)
                .map(detail -> toContext(detail, true))
                .map(List::of)
                .orElse(List.of());
        return RetrievalOutcome.detail(ChatQueryPlanner.emptyPlan(1), jobs);
    }

    private RetrievalOutcome retrieveCount(ChatQueryPlan plan) {
        long total = publicJobQueryService.count(plan.criteria());
        List<Long> ids = publicJobQueryService
                .search(plan.criteria(), 1, plan.limit())
                .items()
                .stream()
                .map(JobListItemResponse::id)
                .toList();
        List<JobContext> jobs = publicJobQueryService.findPublicDetailsByIds(ids).stream()
                .map(detail -> toContext(detail, false))
                .toList();
        return new RetrievalOutcome(RetrievalOutcome.Kind.COUNT, jobs, total, List.of(), plan);
    }

    private RetrievalOutcome retrieveStats(ChatQueryPlan plan) {
        long total = publicJobQueryService.count(plan.criteria());
        List<JobListItemResponse> items = listAll(plan.criteria());
        List<StatsSection> sections = new ArrayList<>();
        if (plan.groupBy() == GroupBy.OVERVIEW) {
            sections.add(new StatsSection(GroupBy.JOB_TYPE,
                    countBy(items, JobListItemResponse::jobType)));
            sections.add(new StatsSection(GroupBy.COMPANY,
                    countBy(items, JobListItemResponse::companyName)));
        } else {
            sections.add(new StatsSection(plan.groupBy(),
                    countBy(items, item -> groupKey(plan.groupBy(), item))));
        }
        return new RetrievalOutcome(
                RetrievalOutcome.Kind.STATS,
                List.of(),
                total,
                sections,
                plan,
                computeSalaryStats(items),
                List.of());
    }

    private List<SalaryStats> computeSalaryStats(List<JobListItemResponse> items) {
        Map<String, SalaryAccumulator> byCurrency = new LinkedHashMap<>();
        for (JobListItemResponse item : items) {
            if (item.salaryMin() == null && item.salaryMax() == null) {
                continue;
            }
            String currency = hasText(item.currency())
                    ? item.currency().trim().toUpperCase(Locale.ROOT)
                    : "";
            BigDecimal low = item.salaryMin() != null ? item.salaryMin() : item.salaryMax();
            BigDecimal high = item.salaryMax() != null ? item.salaryMax() : item.salaryMin();
            byCurrency.computeIfAbsent(currency, key -> new SalaryAccumulator()).add(low, high);
        }
        List<Map.Entry<String, SalaryAccumulator>> entries = new ArrayList<>(byCurrency.entrySet());
        entries.sort(Comparator
                .<Map.Entry<String, SalaryAccumulator>>comparingLong(entry -> entry.getValue().count)
                .reversed()
                .thenComparing(Map.Entry::getKey));
        List<SalaryStats> stats = new ArrayList<>();
        for (Map.Entry<String, SalaryAccumulator> entry : entries) {
            stats.add(entry.getValue().toStats(entry.getKey()));
        }
        return stats;
    }

    private static final class SalaryAccumulator {
        private long count;
        private BigDecimal min;
        private BigDecimal max;
        private BigDecimal sumMid = BigDecimal.ZERO;

        void add(BigDecimal low, BigDecimal high) {
            count++;
            min = min == null || low.compareTo(min) < 0 ? low : min;
            max = max == null || high.compareTo(max) > 0 ? high : max;
            sumMid = sumMid.add(low.add(high).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP));
        }

        SalaryStats toStats(String currency) {
            BigDecimal average = count == 0
                    ? null
                    : sumMid.divide(BigDecimal.valueOf(count), 0, RoundingMode.HALF_UP);
            return new SalaryStats(currency, count, min, max, average);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private List<JobListItemResponse> listAll(JobSearchCriteria criteria) {
        List<JobListItemResponse> items = new ArrayList<>();
        int page = 1;
        while (page <= STATS_MAX_PAGES) {
            PageResponse<JobListItemResponse> response =
                    publicJobQueryService.search(criteria, page, STATS_PAGE_SIZE);
            items.addAll(response.items());
            if (response.items().isEmpty() || page >= response.totalPages()) {
                break;
            }
            page++;
        }
        return items;
    }

    private String groupKey(GroupBy groupBy, JobListItemResponse item) {
        return switch (groupBy) {
            case COMPANY -> item.companyName();
            case JOB_TYPE -> item.jobType();
            case CATEGORY -> item.category() == null ? null : item.category().name();
            case LOCATION -> {
                String specific = promptBuilder.displayLocation(item.location());
                yield specific == null ? "" : specific;
            }
            case OVERVIEW -> "";
        };
    }

    private Map<String, Long> countBy(List<JobListItemResponse> items,
                                      Function<JobListItemResponse, String> keyFn) {
        Map<String, Long> counts = new HashMap<>();
        for (JobListItemResponse item : items) {
            String key = keyFn.apply(item);
            if (key == null) {
                key = "";
            }
            counts.merge(key, 1L, Long::sum);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (left, right) -> left,
                        LinkedHashMap::new));
    }

    private List<JobDetailResponse> findExplicitlyMentionedJobs(String normalizedMessage) {
        if (normalizedMessage.isBlank() || normalizedMessage.length() < 4) {
            return List.of();
        }
        String padded = " " + normalizedMessage + " ";
        List<JobListItemResponse> publicJobs = publicJobQueryService
                .search(ChatQueryPlanner.emptyCriteria(), 1, EXPLICIT_MATCH_SCAN)
                .items();

        List<ExplicitCandidate> candidates = new ArrayList<>();
        for (JobListItemResponse item : publicJobs) {
            addCandidate(candidates, item, item.title(), padded);
            if (item.slug() != null) {
                addCandidate(candidates, item, item.slug().replace('-', ' '), padded);
            }
        }
        if (candidates.isEmpty()) {
            return List.of();
        }

        // Ưu tiên phrase dài trước để title ngắn không match nhầm bên trong title dài.
        candidates.sort(Comparator.comparingInt(ExplicitCandidate::length).reversed()
                .thenComparingInt(ExplicitCandidate::position)
                .thenComparing(candidate -> candidate.item().id()));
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
                .thenComparing(candidate -> candidate.item().id()));

        List<Long> orderedIds = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (ExplicitCandidate candidate : accepted) {
            Long id = candidate.item().id();
            if (seen.add(id)) {
                orderedIds.add(id);
            }
        }
        return publicJobQueryService.findPublicDetailsByIds(orderedIds);
    }

    private void addCandidate(List<ExplicitCandidate> candidates,
                              JobListItemResponse item,
                              String text,
                              String paddedMessage) {
        if (text == null || text.isBlank()) {
            return;
        }
        String key = ChatQueryAnalyzer.normalizeKey(text);
        if (key.length() < 4) {
            return;
        }
        int index = paddedMessage.indexOf(" " + key + " ");
        if (index >= 0) {
            candidates.add(new ExplicitCandidate(item, index + 1, key.length()));
        }
    }

    private record ExplicitCandidate(JobListItemResponse item, int position, int length) {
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
        int size = Math.max(1, Math.min(maxJobs, 10));
        List<Long> orderedIds = ids.stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .limit(size)
                .toList();
        return publicJobQueryService.findPublicDetailsByIds(orderedIds).stream()
                .map(detail -> toContext(detail, true))
                .toList();
    }

    /** Fallback khi history không có citations: tìm job public được nhắc tên trong câu trả lời cũ. */
    @Transactional(readOnly = true)
    public List<JobContext> retrieveDetailedFromText(String text, int maxJobs) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = ChatQueryAnalyzer.normalizeKey(text);
        return findExplicitlyMentionedJobs(normalized).stream()
                .limit(Math.max(1, Math.min(maxJobs, 10)))
                .map(detail -> toContext(detail, true))
                .toList();
    }

    private JobContext toContext(JobDetailResponse detail, boolean detailed) {
        List<String> tags = detail.tags() == null ? List.of() : detail.tags();
        List<ContactInfo> contacts = detailed && detail.contacts() != null
                ? detail.contacts()
                : List.of();
        String url = "/jobs/" + detail.slug() + "-" + detail.id();
        String category = detail.category() == null ? "" : detail.category().name();
        return new JobContext(
                detail.id(),
                detail.title(),
                detail.slug(),
                detail.companyName(),
                category,
                detail.jobType(),
                detail.location(),
                detail.timezone(),
                detail.salaryMin(),
                detail.salaryMax(),
                detail.currency(),
                tags,
                truncate(detail.description(), detailed ? 2000 : 700),
                truncate(detail.requirements(), detailed ? 1500 : 500),
                detail.expiresAt(),
                url,
                contacts
        );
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
