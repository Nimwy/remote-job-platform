package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.remotejobplatform.jobservice.chat.ChatQueryPlan.GroupBy;
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.Kind;
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.SortMode;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.StatsSection;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolSpec;
import com.remotejobplatform.jobservice.dto.CompanyResponse;
import com.remotejobplatform.jobservice.dto.ContactInfo;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;
import com.remotejobplatform.jobservice.service.CompanyService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Thực thi các tool public cho model ngoài. Mọi thao tác đọc job đều đi qua
 * {@link JobRetrievalService}/{@link com.remotejobplatform.jobservice.service.PublicJobQueryService}
 * (không tăng views, không lộ dữ liệu HR/Admin private). Tool chỉ nhận đối số có cấu trúc,
 * không chạy câu truy vấn tùy ý.
 */
@Service
public class ChatToolExecutor {

    static final String UNKNOWN_SLUG = "__unknown__";
    private static final int MAX_SEARCH_LIMIT = 10;
    private static final int MAX_STATS_GROUPS = 20;
    private static final int MAX_COMPANIES = 50;

    private final JobRetrievalService retrievalService;
    private final CompanyService companyService;
    private final ChatQueryPlanner queryPlanner;
    private final ChatPromptBuilder promptBuilder = new ChatPromptBuilder();
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    public ChatToolExecutor(JobRetrievalService retrievalService,
                            CompanyService companyService,
                            ChatQueryPlanner queryPlanner) {
        this.retrievalService = retrievalService;
        this.companyService = companyService;
        this.queryPlanner = queryPlanner;
    }

    public List<ToolSpec> specs() {
        Map<String, Object> searchProperties = filterProperties();
        searchProperties.put("sort", Map.of(
                "type", "string",
                "enum", List.of("newest", "salary_desc", "salary_asc"),
                "description", "Result order. Default newest."));
        searchProperties.put("limit", Map.of(
                "type", "integer",
                "description", "Maximum number of jobs to return (capped by server)."));

        Map<String, Object> countProperties = filterProperties();
        Map<String, Object> statsProperties = filterProperties();
        statsProperties.put("group_by", Map.of(
                "type", "string",
                "enum", List.of("overview", "company", "job_type", "category", "location"),
                "description", "Group statistics by this dimension. Default overview."));

        return List.of(
                new ToolSpec(
                        "search_jobs",
                        "Search public job postings with optional structured filters. Returns total count and jobs ordered by the requested sort; no private data.",
                        Map.of("type", "object", "properties", searchProperties)),
                new ToolSpec(
                        "get_job_detail",
                        "Get full public detail for one job by its public slug (from search_jobs) including description, requirements and public HR contacts.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "id_or_slug", Map.of(
                                                "type", "string",
                                                "description", "Public job slug returned by search_jobs.")),
                                "required", List.of("id_or_slug"))),
                new ToolSpec(
                        "count_jobs",
                        "Count public jobs matching optional filters. Returns the total and a few sample jobs.",
                        Map.of("type", "object", "properties", countProperties)),
                new ToolSpec(
                        "stats",
                        "Aggregate public job counts by company, job type, category, location or overview, optionally filtered, with salary summary by currency.",
                        Map.of("type", "object", "properties", statsProperties)),
                new ToolSpec(
                        "list_companies",
                        "List companies that currently have public jobs with their public job counts.",
                        Map.of("type", "object", "properties", Map.of()))
        );
    }

    public ToolExecution execute(String name, String argumentsJson, int maxJobs) {
        String toolName = name == null ? "" : name.trim();
        JsonNode args;
        try {
            args = parseArguments(argumentsJson);
        } catch (RuntimeException ex) {
            return error(toolName, "invalid_arguments");
        }
        return switch (toolName) {
            case "search_jobs" -> searchJobs(args, maxJobs);
            case "get_job_detail" -> jobDetail(args);
            case "count_jobs" -> countJobs(args, maxJobs);
            case "stats" -> stats(args, maxJobs);
            case "list_companies" -> listCompanies();
            default -> error(toolName, "unknown_tool");
        };
    }

    private ToolExecution searchJobs(JsonNode args, int maxJobs) {
        int limit = clampLimit(args, maxJobs);
        ChatQueryPlan plan = buildPlan(args, Kind.SEARCH, GroupBy.OVERVIEW, limit);
        RetrievalOutcome outcome = retrievalService.executeToolPlan(plan);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", outcome.totalCount());
        result.put("returned", outcome.jobs().size());
        result.put("sort", plan.criteria().sort());
        result.put("jobs", outcome.jobs().stream().map(job -> jobToMap(job, false)).toList());
        if (outcome.jobs().isEmpty()) {
            result.put("message", "No matching public jobs found.");
        }
        return new ToolExecution("search_jobs", toJson(result), outcome.jobs());
    }

    private ToolExecution countJobs(JsonNode args, int maxJobs) {
        int limit = Math.max(1, Math.min(clampLimit(args, maxJobs), 3));
        ChatQueryPlan plan = buildPlan(args, Kind.COUNT, GroupBy.OVERVIEW, limit);
        RetrievalOutcome outcome = retrievalService.executeToolPlan(plan);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", outcome.totalCount());
        result.put("filters", filterSummary(plan.criteria()));
        result.put("sample_jobs", outcome.jobs().stream().map(job -> jobToMap(job, false)).toList());
        return new ToolExecution("count_jobs", toJson(result), outcome.jobs());
    }

    private ToolExecution stats(JsonNode args, int maxJobs) {
        GroupBy groupBy = parseGroupBy(text(args, "group_by"));
        int limit = Math.max(1, Math.min(maxJobs <= 0 ? 5 : maxJobs, MAX_SEARCH_LIMIT));
        ChatQueryPlan plan = buildPlan(args, Kind.STATS, groupBy, limit);
        RetrievalOutcome outcome = retrievalService.executeToolPlan(plan);
        List<Map<String, Object>> sections = new ArrayList<>();
        for (StatsSection section : outcome.statsSections()) {
            List<Map<String, Object>> counts = new ArrayList<>();
            int shown = 0;
            for (Map.Entry<String, Long> entry : section.counts().entrySet()) {
                if (shown >= MAX_STATS_GROUPS) {
                    break;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", displayGroupKey(section.groupBy(), entry.getKey()));
                row.put("count", entry.getValue());
                counts.add(row);
                shown++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("group_by", groupByKey(section.groupBy()));
            item.put("counts", counts);
            sections.add(item);
        }
        List<Map<String, Object>> salaryStats = outcome.salaryStats().stream()
                .map(stats -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("currency", stats.currency());
                    row.put("job_count", stats.jobCount());
                    row.put("min", stats.minSalary());
                    row.put("max", stats.maxSalary());
                    row.put("average", stats.avgSalary());
                    return row;
                })
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", outcome.totalCount());
        result.put("filters", filterSummary(plan.criteria()));
        result.put("sections", sections);
        result.put("salary_stats", salaryStats);
        return new ToolExecution("stats", toJson(result), List.of());
    }

    private ToolExecution jobDetail(JsonNode args) {
        String idOrSlug = firstNonBlank(
                text(args, "id_or_slug"),
                text(args, "slug"),
                text(args, "id"),
                text(args, "query"));
        if (idOrSlug == null) {
            return error("get_job_detail", "missing_id_or_slug");
        }
        RetrievalOutcome outcome = retrievalService.findPublicDetailForTool(idOrSlug);
        if (outcome.jobs().isEmpty()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("found", false);
            result.put("message", "No public job found for that identifier.");
            return new ToolExecution("get_job_detail", toJson(result), List.of());
        }
        JobContext job = outcome.jobs().getFirst();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("job", jobToMap(job, true));
        return new ToolExecution("get_job_detail", toJson(result), outcome.jobs());
    }

    private ToolExecution listCompanies() {
        List<CompanyResponse> companies = companyService.listCompanies();
        List<Map<String, Object>> rows = companies.stream()
                .limit(MAX_COMPANIES)
                .map(company -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("name", company.name());
                    row.put("slug", company.slug());
                    row.put("job_count", company.jobCount());
                    return row;
                })
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", companies.size());
        result.put("companies", rows);
        return new ToolExecution("list_companies", toJson(result), List.of());
    }

    private ChatQueryPlan buildPlan(JsonNode args, Kind kind, GroupBy groupBy, int limit) {
        String categoryArg = trimToNull(text(args, "category"));
        String categorySlug = categoryArg;
        if (categoryArg != null) {
            String resolved = queryPlanner.resolveCategorySlug(categoryArg);
            categorySlug = resolved == null ? UNKNOWN_SLUG : resolved;
        }

        List<String> tagArgs = listArg(args, "tags");
        List<String> tagSlugs = List.of();
        if (!tagArgs.isEmpty()) {
            List<String> resolved = queryPlanner.resolveTagSlugs(tagArgs);
            tagSlugs = resolved.isEmpty() ? List.of(UNKNOWN_SLUG) : resolved;
        }

        String companyArg = trimToNull(text(args, "company"));
        String companySlug = companyArg;
        if (companyArg != null) {
            String resolved = queryPlanner.resolveCompanySlug(companyArg);
            companySlug = resolved == null ? UNKNOWN_SLUG : resolved;
        }

        String jobType = normalizeJobType(text(args, "job_type"));
        BigDecimal salaryMin = decimalArg(args, "salary_min");
        BigDecimal salaryMax = decimalArg(args, "salary_max");
        if (salaryMin != null && salaryMax != null && salaryMin.compareTo(salaryMax) > 0) {
            BigDecimal swap = salaryMin;
            salaryMin = salaryMax;
            salaryMax = swap;
        }

        String locationArg = trimToNull(text(args, "location"));
        String location = null;
        if (locationArg != null && !ChatQueryPlanner.isGenericLocation(locationArg)) {
            String resolved = queryPlanner.resolveLocation(locationArg);
            location = resolved == null ? UNKNOWN_SLUG : resolved;
        }

        String sort = normalizeSort(text(args, "sort"));
        String currency = normalizeCurrency(text(args, "currency"));
        List<String> keywords = ChatQueryPlanner.keywordsFromText(text(args, "query"));
        JobSearchCriteria criteria = new JobSearchCriteria(
                null,
                categorySlug,
                tagSlugs,
                jobType,
                salaryMin,
                salaryMax,
                location,
                null,
                companySlug,
                sort,
                keywords,
                false,
                currency
        );
        SortMode sortMode = switch (sort) {
            case "salary_desc" -> SortMode.SALARY_DESC;
            case "salary_asc" -> SortMode.SALARY_ASC;
            default -> SortMode.NEWEST;
        };
        return new ChatQueryPlan(
                kind,
                criteria,
                limit,
                groupBy,
                sortMode,
                false,
                false,
                null,
                null,
                List.of(),
                jobType,
                location,
                salaryMin,
                salaryMax
        );
    }

    private Map<String, Object> jobToMap(JobContext job, boolean detailed) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("slug", job.slug());
        map.put("title", job.title());
        map.put("company", job.company());
        map.put("category", job.category());
        map.put("employment_type", promptBuilder.formatJobType(job.jobType()));
        map.put("salary", promptBuilder.formatSalary(job, "en"));
        String location = promptBuilder.displayLocation(job.location());
        if (location != null) {
            map.put("location", location);
        }
        if (hasText(job.timezone())) {
            map.put("timezone", job.timezone());
        }
        map.put("skills", job.tags() == null ? List.of() : job.tags());
        map.put("description", detailed ? job.description() : truncate(job.description(), 300));
        map.put("requirements", detailed ? job.requirements() : truncate(job.requirements(), 200));
        if (job.expiresAt() != null) {
            map.put("expires_at", job.expiresAt().toString());
        }
        if (detailed && job.contacts() != null && !job.contacts().isEmpty()) {
            map.put("public_hr_contacts", job.contacts().stream()
                    .map(this::contactToMap)
                    .toList());
        }
        return map;
    }

    private Map<String, Object> contactToMap(ContactInfo contact) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("channel", contact.channel());
        row.put("value", contact.value());
        return row;
    }

    private Map<String, Object> filterSummary(JobSearchCriteria criteria) {
        Map<String, Object> filters = new LinkedHashMap<>();
        if (hasText(criteria.category())) {
            filters.put("category", criteria.category());
        }
        if (criteria.tags() != null && !criteria.tags().isEmpty()) {
            filters.put("tags", criteria.tags());
        }
        if (hasText(criteria.jobType())) {
            filters.put("job_type", criteria.jobType());
        }
        if (criteria.salaryMin() != null) {
            filters.put("salary_min", criteria.salaryMin());
        }
        if (criteria.salaryMax() != null) {
            filters.put("salary_max", criteria.salaryMax());
        }
        if (hasText(criteria.location())) {
            filters.put("location", criteria.location());
        }
        if (hasText(criteria.currency())) {
            filters.put("currency", criteria.currency());
        }
        if (hasText(criteria.companySlug())) {
            filters.put("company", criteria.companySlug());
        }
        if (criteria.keywords() != null && !criteria.keywords().isEmpty()) {
            filters.put("query", criteria.keywords());
        }
        return filters;
    }

    private Map<String, Object> filterProperties() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("query", Map.of(
                "type", "string",
                "description", "Keywords to match in public job title/description (for example Java, React)."));
        properties.put("category", Map.of(
                "type", "string",
                "description", "Public category name or slug, for example backend or Data & AI."));
        properties.put("tags", Map.of(
                "type", "array",
                "items", Map.of("type", "string"),
                "description", "Skill tag names, for example Java, React, Python."));
        properties.put("company", Map.of(
                "type", "string",
                "description", "Company name or slug with public jobs."));
        properties.put("job_type", Map.of(
                "type", "string",
                "enum", List.of("fulltime", "parttime", "freelance", "contract"),
                "description", "Employment type."));
        properties.put("salary_min", Map.of(
                "type", "number",
                "description", "Minimum salary filter."));
        properties.put("salary_max", Map.of(
                "type", "number",
                "description", "Maximum salary filter."));
        properties.put("location", Map.of(
                "type", "string",
                "description", "Specific city/country, for example Ha Noi or Ho Chi Minh."));
        properties.put("currency", Map.of(
                "type", "string",
                "enum", List.of("USD", "VND", "EUR", "SGD", "JPY", "GBP"),
                "description", "Salary currency filter."));
        return properties;
    }

    private JsonNode parseArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return objectMapper.readTree("{}");
        }
        JsonNode node = objectMapper.readTree(argumentsJson);
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Tool arguments must be a JSON object");
        }
        return node;
    }

    private String text(JsonNode args, String field) {
        if (args == null || !args.isObject()) {
            return null;
        }
        JsonNode node = args.get(field);
        if (node == null || node.isNull() || node.isObject() || node.isArray()) {
            return null;
        }
        String value = node.asText();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private List<String> listArg(JsonNode args, String field) {
        if (args == null || !args.isObject()) {
            return List.of();
        }
        JsonNode node = args.get(field);
        if (node == null || node.isNull()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && !item.isNull() && !item.isObject() && !item.isArray()) {
                    String value = item.asText();
                    if (hasText(value)) {
                        values.add(value.trim());
                    }
                }
            }
        } else if (!node.isObject()) {
            String raw = node.asText();
            if (hasText(raw)) {
                for (String part : raw.split(",")) {
                    if (hasText(part)) {
                        values.add(part.trim());
                    }
                }
            }
        }
        return values;
    }

    private BigDecimal decimalArg(JsonNode args, String field) {
        if (args == null || !args.isObject()) {
            return null;
        }
        JsonNode node = args.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            BigDecimal value;
            if (node.isNumber()) {
                value = node.decimalValue();
            } else if (node.isTextual()) {
                value = new BigDecimal(node.asText().trim());
            } else {
                return null;
            }
            return value.compareTo(BigDecimal.ZERO) > 0 ? value : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private int clampLimit(JsonNode args, int maxJobs) {
        int cap = Math.max(1, Math.min(maxJobs <= 0 ? 5 : maxJobs, MAX_SEARCH_LIMIT));
        if (args == null || !args.isObject()) {
            return cap;
        }
        JsonNode node = args.get("limit");
        if (node == null || node.isNull() || node.isObject() || node.isArray()) {
            return cap;
        }
        try {
            int requested = node.isNumber() ? node.intValue() : Integer.parseInt(node.asText().trim());
            if (requested > 0) {
                return Math.max(1, Math.min(requested, cap));
            }
        } catch (RuntimeException ignored) {
            // dùng cap mặc định
        }
        return cap;
    }

    private String normalizeJobType(String raw) {
        if (!hasText(raw)) {
            return null;
        }
        String key = ChatQueryAnalyzer.normalizeKey(raw);
        return switch (key) {
            case "full time", "fulltime", "toan thoi gian" -> "fulltime";
            case "part time", "parttime", "ban thoi gian" -> "parttime";
            case "freelance" -> "freelance";
            case "contract", "hop dong" -> "contract";
            default -> raw.trim().toLowerCase(Locale.ROOT);
        };
    }

    private String normalizeCurrency(String raw) {
        if (!hasText(raw)) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "USD", "VND", "EUR", "SGD", "JPY", "GBP" -> upper;
            default -> "__invalid__";
        };
    }

    private String normalizeSort(String raw) {
        if (!hasText(raw)) {
            return "newest";
        }
        String key = ChatQueryAnalyzer.normalizeKey(raw);
        if (key.equals("salary desc") || key.equals("salarydesc") || key.equals("luong giam dan")) {
            return "salary_desc";
        }
        if (key.equals("salary asc") || key.equals("salaryasc") || key.equals("luong tang dan")) {
            return "salary_asc";
        }
        if (key.equals("newest") || key.equals("latest") || key.equals("moi nhat")) {
            return "newest";
        }
        return "newest";
    }

    private GroupBy parseGroupBy(String raw) {
        if (!hasText(raw)) {
            return GroupBy.OVERVIEW;
        }
        String key = ChatQueryAnalyzer.normalizeKey(raw);
        return switch (key) {
            case "company", "companies", "cong ty" -> GroupBy.COMPANY;
            case "job type", "jobtype", "employment", "employment type", "hinh thuc", "loai hinh" -> GroupBy.JOB_TYPE;
            case "category", "categories", "danh muc" -> GroupBy.CATEGORY;
            case "location", "dia diem" -> GroupBy.LOCATION;
            default -> GroupBy.OVERVIEW;
        };
    }

    private String groupByKey(GroupBy groupBy) {
        return switch (groupBy) {
            case COMPANY -> "company";
            case JOB_TYPE -> "job_type";
            case CATEGORY -> "category";
            case LOCATION -> "location";
            case OVERVIEW -> "overview";
        };
    }

    private String displayGroupKey(GroupBy groupBy, String key) {
        if (!hasText(key)) {
            return "Unspecified";
        }
        if (groupBy == GroupBy.JOB_TYPE) {
            return promptBuilder.formatJobType(key);
        }
        return key;
    }

    private ToolExecution error(String name, String code) {
        return new ToolExecution(name, "{\"error\":\"" + code + "\"}", List.of());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (RuntimeException ex) {
            return "{\"error\":\"serialization_failed\"}";
        }
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String cleaned = value.replaceAll("\\s+", " ").trim();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max) + "...";
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record ToolExecution(String name, String contentJson, List<JobContext> jobs) {
    }
}
