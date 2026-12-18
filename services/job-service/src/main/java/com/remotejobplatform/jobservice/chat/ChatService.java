package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.remotejobplatform.jobservice.chat.ChatHistoryService.ChatSession;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.SaveTurnRequest;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.StoredMessage;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.TurnMetadata;
import com.remotejobplatform.jobservice.chat.ChatPromptBuilder.PromptProfile;
import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.GroupBy;
import com.remotejobplatform.jobservice.chat.ChatSettingsService.ResolvedChatSettings;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolChatResult;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolTraceEntry;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.StatsSection;
import com.remotejobplatform.jobservice.chat.dto.ChatRequest;
import com.remotejobplatform.jobservice.chat.dto.ChatResponse;
import com.remotejobplatform.jobservice.chat.dto.Citation;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final Pattern CONTEXT_LABEL_PATTERN = Pattern.compile(
            "(?im)(?:^|\\n)\\s*(?:[-•*]\\s*)?(?:Company|Salary|Location|Type|Skills|Description|Requirements"
                    + "|Công ty|Lương|Địa điểm|Hình thức|Kỹ năng|Mô tả|Yêu cầu)\\s*:");
    private static final int STATS_TOP_GROUPS = 10;

    private final ChatProviderFactory providerFactory;
    private final ChatSettingsService settingsService;
    private final ChatProperties properties;
    private final JobRetrievalService retrievalService;
    private final KnowledgeService knowledgeService;
    private final ChatToolCallingService toolCallingService;
    private final ChatHistoryService historyService;
    private final ChatPromptBuilder promptBuilder = new ChatPromptBuilder();

    public ChatService(ChatProviderFactory providerFactory,
                       ChatSettingsService settingsService,
                       ChatProperties properties,
                       JobRetrievalService retrievalService,
                       KnowledgeService knowledgeService,
                       ChatToolCallingService toolCallingService,
                       ChatHistoryService historyService) {
        this.providerFactory = providerFactory;
        this.settingsService = settingsService;
        this.properties = properties;
        this.retrievalService = retrievalService;
        this.knowledgeService = knowledgeService;
        this.toolCallingService = toolCallingService;
        this.historyService = historyService;
    }

    /** Tiện ích cho unit test/không có phiên DB; controller luôn truyền session từ cookie. */
    public ChatResponse chat(ChatRequest request) {
        return chat(request, ChatSession.ephemeral());
    }

    public ChatResponse chat(ChatRequest request, ChatSession session) {
        long startedNanos = System.nanoTime();
        ChatSession activeSession = session == null ? ChatSession.ephemeral() : session;
        String language = ChatLanguageDetector.detect(request.message(), request.locale());
        List<Message> history = buildHistory(activeSession, request.message());
        int storedHistoryCount = activeSession.history().size();

        ResolvedChatSettings resolved = resolveSettings();
        ChatProviderConfig providerConfig = resolved.config();
        String activeProvider = providerConfig != null
                ? providerConfig.provider()
                : properties.getProvider();
        PromptProfile profile = promptBuilder.profileForProvider(activeProvider);
        String traceProvider = providerConfig != null ? providerConfig.provider() : "stub";
        String traceModel = providerConfig != null ? providerConfig.model() : null;
        String traceProfile = profile.name();

        boolean followUp = ChatQueryAnalyzer.isFollowUpReference(request.message());
        boolean comparison = ChatQueryAnalyzer.isComparison(request.message());
        List<JobContext> jobs = List.of();
        RetrievalOutcome outcome = null;
        if (followUp) {
            try {
                jobs = resolveReferencedJobs(request, activeSession, properties.getMaxJobs());
                if (jobs.isEmpty()) {
                    jobs = retrievalService.retrieveDetailedFromText(request.message(), properties.getMaxJobs());
                }
            } catch (RuntimeException ex) {
                log.warn("Follow-up job retrieval failed: {}", ex.getMessage());
            }
        } else {
            try {
                outcome = retrievalService.retrieveOutcome(request.message(), properties.getMaxJobs());
                jobs = outcome.jobs();
            } catch (RuntimeException ex) {
                log.warn("Job retrieval failed: {}", ex.getMessage());
            }
            if (outcome != null && outcome.kind() == RetrievalOutcome.Kind.COUNT) {
                String answer = countAnswer(language, outcome);
                Map<String, Object> meta = deterministicMeta(storedHistoryCount);
                putPlanMeta(meta, outcome.plan());
                return persistAndRespond(activeSession, request, language, answer, toCitations(jobs),
                        "COUNT", false, null, traceProvider, traceModel, traceProfile,
                        List.of(), meta, startedNanos);
            }
            if (outcome != null && outcome.kind() == RetrievalOutcome.Kind.STATS) {
                String answer = statsAnswer(language, outcome);
                Map<String, Object> meta = deterministicMeta(storedHistoryCount);
                putPlanMeta(meta, outcome.plan());
                return persistAndRespond(activeSession, request, language, answer, List.of(),
                        "STATS", false, null, traceProvider, traceModel, traceProfile,
                        List.of(), meta, startedNanos);
            }
        }

        List<Citation> citations = toCitations(jobs);
        List<String> addons = new ArrayList<>();
        if (comparison) {
            addons.add(promptBuilder.comparisonAddon(profile, language));
        }
        if (followUp) {
            addons.add(promptBuilder.followUpAddon(profile, language));
        } else if (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL) {
            addons.add(promptBuilder.detailAddon(profile, language));
        }
        String intentAddon = addons.isEmpty() ? null : String.join("\n\n", addons);
        String baseSystemPrompt = promptBuilder.build(
                profile,
                language,
                knowledgeService.knowledge(),
                jobs,
                intentAddon
        );
        ChatProvider provider = providerFactory.providerFor(providerConfig);
        boolean useTools = provider instanceof ToolCallingChatProvider
                && providerConfig != null
                && providerConfig.toolCallingEnabled()
                && !"ollama".equalsIgnoreCase(String.valueOf(providerConfig.provider()).trim());
        String normalMode = normalMode(followUp, outcome, comparison);
        boolean toolFallback = false;
        if (useTools) {
            List<String> toolAddons = new ArrayList<>(addons);
            toolAddons.add(promptBuilder.toolCallingAddon(profile, language));
            String toolPrompt = promptBuilder.build(
                    profile,
                    language,
                    knowledgeService.knowledge(),
                    jobs,
                    String.join("\n\n", toolAddons)
            );
            try {
                ToolChatResult toolResult = toolCallingService.chat(
                        (ToolCallingChatProvider) provider, toolPrompt, history);
                List<JobContext> finalJobs = mergeToolJobs(jobs, toolResult);
                String answer = sanitizeAnswer(toolResult.answer(), language, finalJobs);
                String mode = toolResult.toolUsed() ? "TOOL" : normalMode;
                Map<String, Object> meta = turnMeta(true, toolResult.toolUsed(), false, storedHistoryCount);
                putIntentMeta(meta, comparison, followUp, outcome);
                putPlanMeta(meta, outcome != null ? outcome.plan() : null);
                return persistAndRespond(activeSession, request, language, answer, toCitations(finalJobs),
                        mode, false, toolPrompt, traceProvider, traceModel, traceProfile,
                        toolResult.toolTrace(), meta, startedNanos);
            } catch (RuntimeException ex) {
                log.warn("Tool calling failed; falling back to RAG: {}", ex.getMessage());
                toolFallback = true;
            }
        }

        try {
            String rawAnswer = provider.complete(baseSystemPrompt, history);
            String answer = sanitizeAnswer(rawAnswer, language, jobs);
            Map<String, Object> meta = turnMeta(useTools, false, toolFallback, storedHistoryCount);
            putIntentMeta(meta, comparison, followUp, outcome);
            putPlanMeta(meta, outcome != null ? outcome.plan() : null);
            return persistAndRespond(activeSession, request, language, answer, citations,
                    normalMode, false, baseSystemPrompt, traceProvider, traceModel, traceProfile,
                    List.of(), meta, startedNanos);
        } catch (ChatProviderException ex) {
            log.warn("Chat provider failed: {}", ex.getMessage());
            Map<String, Object> meta = turnMeta(useTools, false, toolFallback, storedHistoryCount);
            putIntentMeta(meta, comparison, followUp, outcome);
            putPlanMeta(meta, outcome != null ? outcome.plan() : null);
            meta.put("provider_error", true);
            return persistAndRespond(activeSession, request, language, fallbackAnswer(language), citations,
                    normalMode, true, baseSystemPrompt, traceProvider, traceModel, traceProfile,
                    List.of(), meta, startedNanos);
        }
    }

    private ResolvedChatSettings resolveSettings() {
        try {
            return settingsService.resolve();
        } catch (RuntimeException ex) {
            log.warn("Chat settings resolution failed: {}", ex.getMessage());
            return new ResolvedChatSettings("stub", null);
        }
    }

    private String normalMode(boolean followUp, RetrievalOutcome outcome, boolean comparison) {
        if (followUp) {
            return "FOLLOW_UP";
        }
        if (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL) {
            return "DETAIL";
        }
        if (comparison) {
            return "COMPARISON";
        }
        return "RAG";
    }

    private Map<String, Object> deterministicMeta(int storedHistoryCount) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("deterministic", true);
        meta.put("history_messages", storedHistoryCount);
        return meta;
    }

    private Map<String, Object> turnMeta(boolean toolCallingEnabled,
                                         boolean toolUsed,
                                         boolean toolFallback,
                                         int storedHistoryCount) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("tool_calling_enabled", toolCallingEnabled);
        meta.put("tool_used", toolUsed);
        meta.put("tool_fallback", toolFallback);
        meta.put("history_messages", storedHistoryCount);
        return meta;
    }

    private void putIntentMeta(Map<String, Object> meta,
                               boolean comparison,
                               boolean followUp,
                               RetrievalOutcome outcome) {
        meta.put("comparison", comparison);
        meta.put("follow_up", followUp);
        meta.put("detail", outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL);
    }

    private void putPlanMeta(Map<String, Object> meta, ChatQueryPlan plan) {
        if (meta == null || plan == null) {
            return;
        }
        Map<String, Object> planMeta = new LinkedHashMap<>();
        planMeta.put("kind", plan.kind().name());
        planMeta.put("sort", plan.sortMode().name());
        planMeta.put("limit", plan.limit());
        planMeta.put("salary_required", plan.criteria() != null && plan.criteria().salaryRequired());
        if (plan.groupBy() != null) {
            planMeta.put("group_by", plan.groupBy().name());
        }
        if (hasText(plan.jobType())) {
            planMeta.put("job_type", plan.jobType());
        }
        if (hasText(plan.companyName())) {
            planMeta.put("company", plan.companyName());
        }
        if (hasText(plan.categoryName())) {
            planMeta.put("category", plan.categoryName());
        }
        if (plan.tagNames() != null && !plan.tagNames().isEmpty()) {
            planMeta.put("tags", plan.tagNames());
        }
        if (hasText(plan.locationName())) {
            planMeta.put("location", plan.locationName());
        }
        if (plan.salaryMin() != null) {
            planMeta.put("salary_min", plan.salaryMin());
        }
        if (plan.salaryMax() != null) {
            planMeta.put("salary_max", plan.salaryMax());
        }
        if (plan.criteria() != null
                && plan.criteria().keywords() != null
                && !plan.criteria().keywords().isEmpty()) {
            planMeta.put("keywords", plan.criteria().keywords());
        }
        if (plan.criteria() != null && hasText(plan.criteria().timezone())) {
            planMeta.put("timezone", plan.criteria().timezone());
        }
        if (plan.criteria() != null && hasText(plan.criteria().currency())) {
            planMeta.put("currency", plan.criteria().currency());
        }
        meta.put("plan", planMeta);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private ChatResponse persistAndRespond(ChatSession session,
                                           ChatRequest request,
                                           String language,
                                           String answer,
                                           List<Citation> citations,
                                           String mode,
                                           boolean degraded,
                                           String systemPrompt,
                                           String provider,
                                           String model,
                                           String promptProfile,
                                           List<ToolTraceEntry> toolTrace,
                                           Map<String, Object> requestMeta,
                                           long startedNanos) {
        long latencyMs = Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000);
        String conversationId = session != null && session.conversationId() != null
                ? session.conversationId().toString()
                : null;
        if (session != null && session.conversationId() != null) {
            try {
                historyService.saveTurn(new SaveTurnRequest(
                        session.conversationId(),
                        language,
                        request.message().trim(),
                        answer,
                        citations,
                        new TurnMetadata(
                                provider,
                                model,
                                promptProfile,
                                mode,
                                degraded,
                                latencyMs,
                                systemPrompt,
                                toolTrace,
                                requestMeta)));
            } catch (RuntimeException ex) {
                log.warn("Cannot persist chat turn: {}", ex.getMessage());
            }
        }
        return new ChatResponse(answer, citations, degraded, conversationId);
    }

    private List<JobContext> mergeToolJobs(List<JobContext> ragJobs, ToolChatResult toolResult) {
        if (!toolResult.jobToolCalled()) {
            return ragJobs;
        }
        if (toolResult.jobs().isEmpty()) {
            return List.of();
        }
        int cap = Math.max(1, Math.min(properties.getMaxJobs(), 10));
        Map<Long, JobContext> merged = new LinkedHashMap<>();
        for (JobContext job : toolResult.jobs()) {
            if (merged.size() >= cap) {
                break;
            }
            merged.putIfAbsent(job.id(), job);
        }
        for (JobContext job : ragJobs) {
            if (merged.size() >= cap) {
                break;
            }
            merged.putIfAbsent(job.id(), job);
        }
        return List.copyOf(merged.values());
    }

    private List<Citation> toCitations(List<JobContext> jobs) {
        return jobs.stream()
                .map(job -> new Citation(job.id(), job.title(), job.url()))
                .toList();
    }

    private List<Message> buildHistory(ChatSession session, String currentMessage) {
        List<Message> messages = new ArrayList<>();
        int max = Math.max(0, properties.getMaxHistory());
        List<StoredMessage> stored = session == null ? List.of() : session.history();
        int start = Math.max(0, stored.size() - max);
        for (StoredMessage item : stored.subList(start, stored.size())) {
            messages.add(new Message(item.role(), item.content()));
        }
        messages.add(new Message("user", currentMessage.trim()));
        return messages;
    }

    private List<JobContext> resolveReferencedJobs(ChatRequest request, ChatSession session, int maxJobs) {
        List<StoredMessage> history = session == null ? List.of() : session.history();
        if (history.isEmpty()) {
            return List.of();
        }
        StoredMessage lastAssistant = null;
        for (int index = history.size() - 1; index >= 0; index--) {
            StoredMessage message = history.get(index);
            if ("assistant".equals(message.role())) {
                lastAssistant = message;
                break;
            }
        }
        if (lastAssistant == null) {
            return List.of();
        }
        List<Citation> citations = lastAssistant.citations();
        if (citations != null && !citations.isEmpty()) {
            List<Long> ids = citations.stream()
                    .map(Citation::id)
                    .filter(id -> id != null && id > 0)
                    .distinct()
                    .toList();
            if (!ids.isEmpty()) {
                Integer ordinal = ChatQueryAnalyzer.referenceOrdinal(request.message());
                if (ordinal != null) {
                    if (ordinal < 0 || ordinal >= ids.size()) {
                        return List.of();
                    }
                    ids = List.of(ids.get(ordinal));
                }
                return retrievalService.retrieveDetailedByIds(ids, maxJobs);
            }
        }
        return retrievalService.retrieveDetailedFromText(lastAssistant.content(), maxJobs);
    }

    private String countAnswer(String language, RetrievalOutcome outcome) {
        boolean en = "en".equals(language);
        long total = outcome.totalCount();
        List<String> filters = filterLabels(outcome.plan(), language);
        if (total <= 0) {
            if (filters.isEmpty()) {
                return en
                        ? "There are currently no public job openings."
                        : "Hiện chưa có tin tuyển dụng công khai nào.";
            }
            return en
                    ? "There are currently no public job openings matching these filters ("
                            + String.join(", ", filters) + ")."
                    : "Hiện chưa có tin tuyển dụng công khai nào phù hợp với bộ lọc ("
                            + String.join(", ", filters) + ").";
        }
        StringBuilder answer = new StringBuilder(en
                ? "There are **" + total + "** public job openings"
                : "Hiện có **" + total + "** tin tuyển dụng công khai");
        if (!filters.isEmpty()) {
            answer.append(en ? " matching your filters (" : " phù hợp với bộ lọc (")
                    .append(String.join(", ", filters))
                    .append(')');
        }
        answer.append('.');
        if (!outcome.jobs().isEmpty()) {
            answer.append(en
                    ? " You can view a few suggestions below."
                    : " Bạn có thể xem một vài tin gợi ý bên dưới.");
        }
        return answer.toString();
    }

    private String statsAnswer(String language, RetrievalOutcome outcome) {
        boolean en = "en".equals(language);
        long total = outcome.totalCount();
        List<String> filters = filterLabels(outcome.plan(), language);
        if (total <= 0) {
            if (filters.isEmpty()) {
                return en
                        ? "There are currently no public job openings to summarize."
                        : "Hiện chưa có tin tuyển dụng công khai nào để thống kê.";
            }
            return en
                    ? "There are currently no public job openings matching these filters ("
                            + String.join(", ", filters) + ")."
                    : "Hiện chưa có tin tuyển dụng công khai nào phù hợp với bộ lọc ("
                            + String.join(", ", filters) + ").";
        }

        GroupBy groupBy = outcome.plan().groupBy();
        StringBuilder answer = new StringBuilder();
        if (groupBy == GroupBy.OVERVIEW) {
            answer.append(en
                    ? "There are **" + total + "** public job openings"
                    : "Hiện có **" + total + "** tin tuyển dụng công khai");
            if (!filters.isEmpty()) {
                answer.append(en ? " matching (" : " phù hợp với bộ lọc (")
                        .append(String.join(", ", filters))
                        .append(')');
            }
            answer.append(".\n");
            for (StatsSection section : outcome.statsSections()) {
                answer.append(groupHeading(section.groupBy(), en))
                        .append(": ")
                        .append(formatCountsInline(section, en))
                        .append('\n');
            }
            return answer.toString().trim();
        }

        answer.append(statsTitle(groupBy, en));
        if (!filters.isEmpty()) {
            answer.append(" (").append(String.join(", ", filters)).append(')');
        }
        answer.append(en
                ? " — total **" + total + "** jobs:\n"
                : " — tổng **" + total + "** tin:\n");
        for (StatsSection section : outcome.statsSections()) {
            appendStatsLines(answer, section, en);
        }
        return answer.toString().trim();
    }

    private List<String> filterLabels(ChatQueryPlan plan, String language) {
        boolean en = "en".equals(language);
        List<String> parts = new ArrayList<>();
        if (plan.companyName() != null) {
            parts.add((en ? "company " : "công ty ") + plan.companyName());
        }
        if (plan.categoryName() != null) {
            parts.add((en ? "category " : "danh mục ") + plan.categoryName());
        }
        if (plan.tagNames() != null && !plan.tagNames().isEmpty()) {
            parts.add((en ? "skills " : "kỹ năng ") + String.join(", ", plan.tagNames()));
        }
        if (plan.jobType() != null) {
            parts.add((en ? "type " : "hình thức ") + promptBuilder.formatJobType(plan.jobType()));
        }
        if (plan.locationName() != null) {
            parts.add((en ? "location " : "địa điểm ") + plan.locationName());
        }
        if (plan.criteria() != null && hasText(plan.criteria().currency())) {
            parts.add((en ? "currency " : "tiền tệ ") + plan.criteria().currency());
        }
        if (plan.salaryMin() != null && plan.salaryMax() != null) {
            parts.add((en ? "salary " : "lương ")
                    + formatAmount(plan.salaryMin()) + " - " + formatAmount(plan.salaryMax()));
        } else if (plan.salaryMin() != null) {
            parts.add(en ? "salary from " + formatAmount(plan.salaryMin())
                    : "lương từ " + formatAmount(plan.salaryMin()));
        } else if (plan.salaryMax() != null) {
            parts.add(en ? "salary up to " + formatAmount(plan.salaryMax())
                    : "lương tối đa " + formatAmount(plan.salaryMax()));
        }
        return parts;
    }

    private String statsTitle(GroupBy groupBy, boolean en) {
        return switch (groupBy) {
            case COMPANY -> en ? "Public job statistics by company" : "Thống kê tin tuyển dụng công khai theo công ty";
            case JOB_TYPE -> en
                    ? "Public job statistics by employment type"
                    : "Thống kê tin tuyển dụng công khai theo hình thức làm việc";
            case CATEGORY -> en ? "Public job statistics by category" : "Thống kê tin tuyển dụng công khai theo danh mục";
            case LOCATION -> en ? "Public job statistics by location" : "Thống kê tin tuyển dụng công khai theo địa điểm";
            case OVERVIEW -> en ? "Public job statistics" : "Thống kê tin tuyển dụng công khai";
        };
    }

    private String groupHeading(GroupBy groupBy, boolean en) {
        return switch (groupBy) {
            case COMPANY -> en ? "By company" : "Theo công ty";
            case JOB_TYPE -> en ? "By employment type" : "Theo hình thức làm việc";
            case CATEGORY -> en ? "By category" : "Theo danh mục";
            case LOCATION -> en ? "By location" : "Theo địa điểm";
            case OVERVIEW -> en ? "Overview" : "Tổng quan";
        };
    }

    private String formatCountsInline(StatsSection section, boolean en) {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(section.counts().entrySet());
        StringBuilder builder = new StringBuilder();
        int shown = 0;
        for (Map.Entry<String, Long> entry : entries) {
            if (shown >= STATS_TOP_GROUPS) {
                break;
            }
            if (shown > 0) {
                builder.append(", ");
            }
            builder.append(displayGroupKey(section.groupBy(), entry.getKey(), en))
                    .append(' ')
                    .append(entry.getValue());
            shown++;
        }
        if (entries.size() > shown) {
            builder.append(en ? ", ..." : ", ...");
        }
        return builder.toString();
    }

    private void appendStatsLines(StringBuilder builder, StatsSection section, boolean en) {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(section.counts().entrySet());
        int shown = 0;
        for (Map.Entry<String, Long> entry : entries) {
            if (shown >= STATS_TOP_GROUPS) {
                break;
            }
            long count = entry.getValue();
            builder.append("- ")
                    .append(displayGroupKey(section.groupBy(), entry.getKey(), en))
                    .append(": ")
                    .append(count)
                    .append(' ')
                    .append(en ? (count == 1 ? "job" : "jobs") : "tin")
                    .append('\n');
            shown++;
        }
        if (entries.size() > shown) {
            int remaining = entries.size() - shown;
            builder.append(en
                    ? "- ... and " + remaining + " more\n"
                    : "- ... và " + remaining + " nhóm khác\n");
        }
    }

    private String displayGroupKey(GroupBy groupBy, String key, boolean en) {
        if (key == null || key.isBlank()) {
            return en ? "Unspecified" : "Không xác định";
        }
        if (groupBy == GroupBy.JOB_TYPE) {
            return promptBuilder.formatJobType(key);
        }
        return key;
    }

    private String formatAmount(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private String sanitizeAnswer(String rawAnswer, String language, List<JobContext> jobs) {
        if (rawAnswer == null || rawAnswer.isBlank()) {
            return jobs.isEmpty() ? noJobsAnswer(language) : summarizeJobs(language, jobs);
        }
        String answer = rawAnswer.trim();
        if (looksLikeRawDump(answer) || looksLikePromptLeak(answer)) {
            log.warn("Chat provider returned raw job-context or prompt-leak format; using concise fallback");
            return jobs.isEmpty() ? noJobsAnswer(language) : summarizeJobs(language, jobs);
        }
        return answer;
    }

    private boolean looksLikeRawDump(String answer) {
        String lower = answer.toLowerCase(Locale.ROOT);
        if (lower.contains("id=")
                || lower.contains("company=")
                || lower.contains("category=")
                || lower.contains("timezone=")
                || lower.contains("tags=")
                || lower.contains("salary=")
                || lower.contains(" | ")) {
            return true;
        }
        Matcher matcher = CONTEXT_LABEL_PATTERN.matcher(answer);
        int labels = 0;
        while (matcher.find() && labels < 2) {
            labels++;
        }
        return labels >= 2;
    }

    private boolean looksLikePromptLeak(String answer) {
        String lower = answer.toLowerCase(Locale.ROOT);
        return lower.contains("===== knowledge")
                || lower.contains("===== jobs")
                || lower.contains("system prompt")
                || lower.contains("developer instructions");
    }

    private String summarizeJobs(String language, List<JobContext> jobs) {
        List<JobContext> top = jobs.stream().limit(3).toList();
        StringBuilder builder = new StringBuilder();
        if ("en".equals(language)) {
            builder.append(top.size() == 1 ? "A matching job: " : "Some matching jobs:\n");
            for (JobContext job : top) {
                builder.append(describeJob("en", job)).append('\n');
                appendContactsIfPresent(builder, job, true);
            }
            builder.append("See the source links below for details and HR contact.");
            return builder.toString().trim();
        }
        builder.append(top.size() == 1 ? "Tin phù hợp: " : "Một số tin phù hợp:\n");
        for (JobContext job : top) {
            builder.append(describeJob("vi", job)).append('\n');
            appendContactsIfPresent(builder, job, false);
        }
        builder.append("Bạn có thể xem chi tiết và liên hệ HR trong tin tuyển dụng bên dưới.");
        return builder.toString().trim();
    }

    private void appendContactsIfPresent(StringBuilder builder, JobContext job, boolean en) {
        if (job.contacts() == null || job.contacts().isEmpty()) {
            return;
        }
        String contacts = job.contacts().stream()
                .map(contact -> contact.channel() + ": " + contact.value())
                .reduce((left, right) -> left + "; " + right)
                .orElse("");
        builder.append("- ")
                .append(en ? "Public HR contact: " : "Liên hệ HR công khai: ")
                .append(contacts)
                .append('\n');
    }

    private String describeJob(String language, JobContext job) {
        String salary = promptBuilder.formatSalary(job, language);
        String jobType = promptBuilder.formatJobType(job.jobType());
        String location = promptBuilder.displayLocation(job.location());
        if ("en".equals(language)) {
            String line = "- " + job.title() + " at " + promptBuilder.nullToEmpty(job.company())
                    + " — salary: " + salary + ", type: " + jobType;
            return location == null ? line : line + ", location: " + location;
        }
        String line = "- " + job.title() + " tại " + promptBuilder.nullToEmpty(job.company())
                + ", lương " + salary + ", hình thức " + jobType;
        return location == null ? line : line + ", địa điểm " + location;
    }

    private String noJobsAnswer(String language) {
        if ("en".equals(language)) {
            return "I could not find a matching public job for your question.";
        }
        return "Tôi chưa tìm thấy tin tuyển dụng công khai nào phù hợp với câu hỏi của bạn.";
    }

    private String fallbackAnswer(String language) {
        if ("en".equals(language)) {
            return "The AI assistant is temporarily unavailable. Please try again in a moment.";
        }
        return "Trợ lý AI tạm thời chưa phản hồi được. Vui lòng thử lại sau ít phút.";
    }
}
