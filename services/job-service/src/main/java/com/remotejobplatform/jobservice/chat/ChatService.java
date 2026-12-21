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
import com.remotejobplatform.jobservice.chat.ChatQueryPlan.SortMode;
import com.remotejobplatform.jobservice.chat.ChatSettingsService.ResolvedChatSettings;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolChatResult;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolTraceEntry;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.RelaxedFilter;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.SalaryStats;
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
    private static final Pattern URL_LEAK_PATTERN = Pattern.compile(
            "(?i)(https?://|www\\.|/jobs/[a-z0-9-]+|\\[[^\\]]+\\]\\([^)]+\\))");
    private static final Pattern HEADING_LEAK_PATTERN = Pattern.compile(
            "(?m)^\\s{0,3}#{1,6}\\s+\\S");
    private static final Pattern TABLE_LEAK_PATTERN = Pattern.compile(
            "(?m)^\\s*\\|.*\\|\\s*$|^\\s*:?-{3,}:?\\s*\\|");
    private static final Pattern HTML_LEAK_PATTERN = Pattern.compile(
            "(?i)</?(?:div|span|table|tr|td|th|p|br|ul|ol|li|h[1-6]|strong|em|a|code|pre|script|style)\\b[^>]*>");
    private static final Pattern CODE_FENCE_PATTERN = Pattern.compile("```");
    private static final Pattern CJK_PATTERN = Pattern.compile("[\\u4E00-\\u9FFF]");
    private static final Pattern REMOTE_LOCATION_PATTERN = Pattern.compile(
            "(?:địa điểm|nơi làm việc|location|work location)\\s*(?:làm việc\\s*)?"
                    + "(?:là|is|:|-|–)?\\s*(?:100\\s*%\\s*)?remote\\b"
                    + "|(?:^|[\\s(])(?:ở|tại)\\s+remote\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.MULTILINE);
    private static final String CURRENCY_TOKEN =
            "(?:usd|vnd|eur|sgd|jpy|gbp|vnđ|đô|s\\$|\\$|€|₫|£|¥|đ)";
    private static final String SALARY_NUMBER =
            "(\\d{1,3}(?:[.,]\\d{3})+|\\d+(?:[.,]\\d+)?)";
    private static final Pattern SALARY_RANGE_CLAIM_PATTERN = Pattern.compile(
            "(?<![\\p{L}\\d])" + SALARY_NUMBER
                    + "\\s*(?:-|–|—|đến|den|to|and|và|va)\\s*" + SALARY_NUMBER
                    + "\\s*(" + CURRENCY_TOKEN + ")(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SALARY_PREFIX_CLAIM_PATTERN = Pattern.compile(
            "(?<![\\p{L}])(" + CURRENCY_TOKEN + ")\\s*" + SALARY_NUMBER + "(?![\\p{L}\\d])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SALARY_SUFFIX_CLAIM_PATTERN = Pattern.compile(
            SALARY_NUMBER + "\\s*(" + CURRENCY_TOKEN + ")(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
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
            if (outcome != null
                    && outcome.kind() == RetrievalOutcome.Kind.SEARCH
                    && isDeterministicListRequest(request.message(), outcome.plan(), comparison, followUp)) {
                int target = displayTargetCount(outcome.plan());
                List<JobContext> displayed = outcome.jobs().stream().limit(target).toList();
                String answer = listAnswer(language, outcome.plan(), displayed, target,
                        outcome.relaxedFilters());
                String mode = outcome.plan().sortMode() == SortMode.NEWEST ? "LIST" : "RANKING";
                String systemPrompt = promptBuilder.build(
                        profile,
                        language,
                        knowledgeService.knowledge(),
                        displayed,
                        null);
                Map<String, Object> meta = deterministicMeta(storedHistoryCount);
                putPlanMeta(meta, outcome.plan());
                putRelaxationMeta(meta, outcome);
                meta.put("list_answer", true);
                return persistAndRespond(activeSession, request, language, answer, toCitations(displayed),
                        mode, false, systemPrompt, traceProvider, traceModel, traceProfile,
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
        if (outcome != null && !outcome.relaxedFilters().isEmpty()) {
            List<String> relaxedLabels = relaxedFilterLabels(
                    outcome.plan(), outcome.relaxedFilters(), language);
            addons.add(promptBuilder.relaxationAddon(profile, language, relaxedLabels));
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
                boolean detailContext = followUp
                        || (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL)
                        || toolResult.toolTrace().stream()
                                .anyMatch(entry -> "get_job_detail".equals(entry.name()));
                SanitizedAnswer sanitized = sanitizeAnswer(
                        toolResult.answer(), language, finalJobs, outcome, detailContext);
                String answer = sanitized.text();
                String mode = toolResult.toolUsed() ? "TOOL" : normalMode;
                Map<String, Object> meta = turnMeta(true, toolResult.toolUsed(), false, storedHistoryCount);
                putIntentMeta(meta, comparison, followUp, outcome);
                putPlanMeta(meta, outcome != null ? outcome.plan() : null);
                putRelaxationMeta(meta, outcome);
                putGuardrailMeta(meta, sanitized);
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
            boolean detailContext = followUp
                    || (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL);
            SanitizedAnswer sanitized = sanitizeAnswer(rawAnswer, language, jobs, outcome, detailContext);
            String answer = sanitized.text();
            Map<String, Object> meta = turnMeta(useTools, false, toolFallback, storedHistoryCount);
            putIntentMeta(meta, comparison, followUp, outcome);
            putPlanMeta(meta, outcome != null ? outcome.plan() : null);
            putRelaxationMeta(meta, outcome);
            putGuardrailMeta(meta, sanitized);
            return persistAndRespond(activeSession, request, language, answer, citations,
                    normalMode, false, baseSystemPrompt, traceProvider, traceModel, traceProfile,
                    List.of(), meta, startedNanos);
        } catch (ChatProviderException ex) {
            log.warn("Chat provider failed: {}", ex.getMessage());
            Map<String, Object> meta = turnMeta(useTools, false, toolFallback, storedHistoryCount);
            putIntentMeta(meta, comparison, followUp, outcome);
            putPlanMeta(meta, outcome != null ? outcome.plan() : null);
            putRelaxationMeta(meta, outcome);
            meta.put("provider_error", true);
            return persistAndRespond(activeSession, request, language, fallbackAnswer(language), citations,
                    normalMode, true, baseSystemPrompt, traceProvider, traceModel, traceProfile,
                    List.of(), meta, startedNanos);
        }
    }

    public ChatResponse streamChat(ChatRequest request, ChatSession session, ChatStreamSink sink) {
        long startedNanos = System.nanoTime();
        ChatSession activeSession = session == null ? ChatSession.ephemeral() : session;
        String conversationId = conversationId(activeSession);
        sink.meta(conversationId);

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
                    jobs = retrievalService.retrieveDetailedFromText(
                            request.message(), properties.getMaxJobs());
                }
            } catch (RuntimeException ex) {
                log.warn("Follow-up job retrieval failed: {}", ex.getMessage());
            }
        } else {
            sink.status("retrieving");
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
                return emitCompleteAnswer(activeSession, request, sink, language, answer,
                        toCitations(jobs), "COUNT", false, null, traceProvider, traceModel,
                        traceProfile, List.of(), meta, startedNanos, "deterministic");
            }
            if (outcome != null && outcome.kind() == RetrievalOutcome.Kind.STATS) {
                String answer = statsAnswer(language, outcome);
                Map<String, Object> meta = deterministicMeta(storedHistoryCount);
                putPlanMeta(meta, outcome.plan());
                return emitCompleteAnswer(activeSession, request, sink, language, answer,
                        List.of(), "STATS", false, null, traceProvider, traceModel,
                        traceProfile, List.of(), meta, startedNanos, "deterministic");
            }
            if (outcome != null
                    && outcome.kind() == RetrievalOutcome.Kind.SEARCH
                    && isDeterministicListRequest(request.message(), outcome.plan(), comparison, followUp)) {
                int target = displayTargetCount(outcome.plan());
                List<JobContext> displayed = outcome.jobs().stream().limit(target).toList();
                String answer = listAnswer(language, outcome.plan(), displayed, target,
                        outcome.relaxedFilters());
                String mode = outcome.plan().sortMode() == SortMode.NEWEST ? "LIST" : "RANKING";
                String systemPrompt = promptBuilder.build(
                        profile,
                        language,
                        knowledgeService.knowledge(),
                        displayed,
                        null);
                Map<String, Object> meta = deterministicMeta(storedHistoryCount);
                putPlanMeta(meta, outcome.plan());
                putRelaxationMeta(meta, outcome);
                meta.put("list_answer", true);
                return emitCompleteAnswer(activeSession, request, sink, language, answer,
                        toCitations(displayed), mode, false, systemPrompt, traceProvider, traceModel,
                        traceProfile, List.of(), meta, startedNanos, "deterministic");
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
        if (outcome != null && !outcome.relaxedFilters().isEmpty()) {
            List<String> relaxedLabels = relaxedFilterLabels(
                    outcome.plan(), outcome.relaxedFilters(), language);
            addons.add(promptBuilder.relaxationAddon(profile, language, relaxedLabels));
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
            sink.status("tools");
            try {
                ToolChatResult toolResult = toolCallingService.chat(
                        (ToolCallingChatProvider) provider, toolPrompt, history);
                if (sink.isCancelled()) {
                    log.info("Chat stream cancelled after tool call");
                    return new ChatResponse("", List.of(), false, conversationId);
                }
                List<JobContext> finalJobs = mergeToolJobs(jobs, toolResult);
                boolean detailContext = followUp
                        || (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL)
                        || toolResult.toolTrace().stream()
                                .anyMatch(entry -> "get_job_detail".equals(entry.name()));
                SanitizedAnswer sanitized = sanitizeAnswer(
                        toolResult.answer(), language, finalJobs, outcome, detailContext);
                String answer = sanitized.text();
                String mode = toolResult.toolUsed() ? "TOOL" : normalMode;
                Map<String, Object> meta = turnMeta(true, toolResult.toolUsed(), false, storedHistoryCount);
                putIntentMeta(meta, comparison, followUp, outcome);
                putPlanMeta(meta, outcome != null ? outcome.plan() : null);
                putRelaxationMeta(meta, outcome);
                putGuardrailMeta(meta, sanitized);
                return emitCompleteAnswer(activeSession, request, sink, language, answer,
                        toCitations(finalJobs), mode, false, toolPrompt, traceProvider, traceModel,
                        traceProfile, toolResult.toolTrace(), meta, startedNanos, "generating");
            } catch (RuntimeException ex) {
                if (sink.isCancelled()) {
                    log.info("Chat stream cancelled during tool call");
                    return new ChatResponse("", List.of(), false, conversationId);
                }
                log.warn("Tool calling failed; falling back to RAG stream: {}", ex.getMessage());
                toolFallback = true;
            }
        }

        if (provider instanceof StreamingChatProvider streamingProvider) {
            StringBuilder accumulated = new StringBuilder();
            sink.status("thinking");
            try {
                String rawAnswer = streamingProvider.streamComplete(
                        baseSystemPrompt,
                        history,
                        new StreamingChatProvider.StreamCallbacks() {
                            @Override
                            public void onDelta(String text) {
                                if (sink.isCancelled()) {
                                    throw new ChatProviderException("Chat stream cancelled");
                                }
                                accumulated.append(text);
                                sink.delta(text);
                            }

                            @Override
                            public boolean isCancelled() {
                                return sink.isCancelled();
                            }
                        });
                if (sink.isCancelled()) {
                    log.info("Chat stream cancelled by client");
                    return new ChatResponse("", List.of(), false, conversationId);
                }
                boolean detailContext = followUp
                        || (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL);
                String accumulatedText = accumulated.toString();
                String raw = rawAnswer == null || rawAnswer.isBlank() ? accumulatedText : rawAnswer;
                SanitizedAnswer sanitized = sanitizeAnswer(
                        raw, language, jobs, outcome, detailContext);
                String finalAnswer = sanitized.text();
                Map<String, Object> meta = turnMeta(
                        useTools, false, toolFallback, storedHistoryCount);
                putIntentMeta(meta, comparison, followUp, outcome);
                putPlanMeta(meta, outcome != null ? outcome.plan() : null);
                putRelaxationMeta(meta, outcome);
                putGuardrailMeta(meta, sanitized);
                meta.put("streamed", true);
                if (sink.isCancelled()) {
                    log.info("Chat stream cancelled before final persistence");
                    return new ChatResponse("", List.of(), false, conversationId);
                }
                ChatResponse response = persistAndRespond(
                        activeSession, request, language, finalAnswer, citations, normalMode,
                        false, baseSystemPrompt, traceProvider, traceModel, traceProfile,
                        List.of(), meta, startedNanos);
                if (!sink.isCancelled()) {
                    if (accumulatedText.isEmpty()) {
                        sink.delta(finalAnswer);
                    } else if (sanitized.reason() != null
                            || !finalAnswer.equals(accumulatedText.trim())) {
                        sink.replace(finalAnswer,
                                sanitized.reason() != null ? sanitized.reason() : "normalized");
                    }
                    sink.done(response, normalMode);
                }
                return response;
            } catch (ChatProviderException ex) {
                if (sink.isCancelled()) {
                    log.info("Chat stream cancelled during provider error");
                    return new ChatResponse("", List.of(), false, conversationId);
                }
                log.warn("Chat provider failed during stream: {}", ex.getMessage());
                String fallback = fallbackAnswer(language);
                Map<String, Object> meta = turnMeta(
                        useTools, false, toolFallback, storedHistoryCount);
                putIntentMeta(meta, comparison, followUp, outcome);
                putPlanMeta(meta, outcome != null ? outcome.plan() : null);
                putRelaxationMeta(meta, outcome);
                meta.put("provider_error", true);
                if (accumulated.length() > 0) {
                    meta.put("streamed", true);
                    ChatResponse response = persistAndRespond(
                            activeSession, request, language, fallback, citations, normalMode,
                            true, baseSystemPrompt, traceProvider, traceModel, traceProfile,
                            List.of(), meta, startedNanos);
                    if (!sink.isCancelled()) {
                        sink.replace(fallback, "provider_error");
                        sink.done(response, normalMode);
                    }
                    return response;
                }
                return emitCompleteAnswer(activeSession, request, sink, language, fallback,
                        citations, normalMode, true, baseSystemPrompt, traceProvider, traceModel,
                        traceProfile, List.of(), meta, startedNanos, "generating");
            }
        }

        sink.status("thinking");
        try {
            String rawAnswer = provider.complete(baseSystemPrompt, history);
            if (sink.isCancelled()) {
                log.info("Chat stream cancelled by client");
                return new ChatResponse("", List.of(), false, conversationId);
            }
            boolean detailContext = followUp
                    || (outcome != null && outcome.kind() == RetrievalOutcome.Kind.DETAIL);
            SanitizedAnswer sanitized = sanitizeAnswer(
                    rawAnswer, language, jobs, outcome, detailContext);
            Map<String, Object> meta = turnMeta(useTools, false, toolFallback, storedHistoryCount);
            putIntentMeta(meta, comparison, followUp, outcome);
            putPlanMeta(meta, outcome != null ? outcome.plan() : null);
            putRelaxationMeta(meta, outcome);
            putGuardrailMeta(meta, sanitized);
            return emitCompleteAnswer(activeSession, request, sink, language, sanitized.text(),
                    citations, normalMode, false, baseSystemPrompt, traceProvider, traceModel,
                    traceProfile, List.of(), meta, startedNanos, "generating");
        } catch (ChatProviderException ex) {
            if (sink.isCancelled()) {
                log.info("Chat stream cancelled during provider error");
                return new ChatResponse("", List.of(), false, conversationId);
            }
            log.warn("Chat provider failed: {}", ex.getMessage());
            Map<String, Object> meta = turnMeta(useTools, false, toolFallback, storedHistoryCount);
            putIntentMeta(meta, comparison, followUp, outcome);
            putPlanMeta(meta, outcome != null ? outcome.plan() : null);
            putRelaxationMeta(meta, outcome);
            meta.put("provider_error", true);
            return emitCompleteAnswer(activeSession, request, sink, language,
                    fallbackAnswer(language), citations, normalMode, true, baseSystemPrompt,
                    traceProvider, traceModel, traceProfile, List.of(), meta, startedNanos,
                    "generating");
        }
    }

    private ChatResponse emitCompleteAnswer(ChatSession activeSession,
                                            ChatRequest request,
                                            ChatStreamSink sink,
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
                                            Map<String, Object> meta,
                                            long startedNanos,
                                            String stage) {
        String conversationId = conversationId(activeSession);
        if (sink.isCancelled()) {
            log.info("Chat stream cancelled before response persistence");
            return new ChatResponse("", citations == null ? List.of() : citations, degraded, conversationId);
        }
        Map<String, Object> streamMeta = new LinkedHashMap<>(meta == null ? Map.of() : meta);
        streamMeta.put("streamed", true);
        ChatResponse response = persistAndRespond(
                activeSession, request, language, answer, citations, mode, degraded,
                systemPrompt, provider, model, promptProfile, toolTrace, streamMeta, startedNanos);
        if (!sink.isCancelled()) {
            sink.status(stage);
            sink.delta(answer);
            sink.done(response, mode);
        }
        return response;
    }

    private String conversationId(ChatSession session) {
        return session != null && session.conversationId() != null
                ? session.conversationId().toString()
                : null;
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
        planMeta.put("explicit_limit_requested", plan.explicitLimitRequested());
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

    private void putGuardrailMeta(Map<String, Object> meta, SanitizedAnswer sanitized) {
        if (sanitized != null && sanitized.reason() != null) {
            meta.put("guardrail_fallback", sanitized.reason());
        }
    }

    private void putRelaxationMeta(Map<String, Object> meta, RetrievalOutcome outcome) {
        if (outcome == null || outcome.relaxedFilters().isEmpty()) {
            return;
        }
        meta.put("relaxed_filters", outcome.relaxedFilters().stream()
                .map(filter -> filter.name().toLowerCase(Locale.ROOT))
                .toList());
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

    private boolean isDeterministicListRequest(String message,
                                               ChatQueryPlan plan,
                                               boolean comparison,
                                               boolean followUp) {
        if (comparison || followUp || plan == null || plan.detailRequested()) {
            return false;
        }
        String normalized = ChatQueryAnalyzer.normalizeKey(message);
        String padded = " " + normalized + " ";
        if (hasAdviceWords(padded)) {
            return false;
        }
        if (plan.sortMode() != SortMode.NEWEST || plan.explicitLimitRequested()) {
            return true;
        }
        return hasListIntent(padded);
    }

    private boolean hasAdviceWords(String padded) {
        return containsAnyPhrase(padded,
                " tu van ", " hoc ", " cach ", " lam sao ", " nhu the nao ", " the nao ",
                " tai sao ", " vi sao ", " kinh nghiem ", " lo trinh ", " chuan bi ",
                " phong van ", " cv ", " resume ", " huong dan ", " quy trinh ",
                " dieu kien ", " yeu cau ", " bao gio ");
    }

    private boolean hasListIntent(String padded) {
        return containsAnyPhrase(padded,
                " liet ke ", " danh sach ", " list ", " show ", " hien thi ",
                " job nao ", " viec nao ", " cong viec nao ", " vi tri nao ", " tin nao ",
                " co job nao ", " co viec nao ", " co nhung job ", " co nhung viec ",
                " nhung job ", " nhung viec ", " cac job ", " cac viec ", " jobs ",
                " vacancies ", " tim kiem job ", " tim kiem viec ");
    }

    private boolean containsAnyPhrase(String padded, String... phrases) {
        for (String phrase : phrases) {
            if (padded.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private int displayTargetCount(ChatQueryPlan plan) {
        int max = Math.max(1, Math.min(plan.limit(), Math.max(1, Math.min(properties.getMaxJobs(), 10))));
        if (plan.explicitLimitRequested()) {
            return max;
        }
        if (plan.sortMode() != SortMode.NEWEST) {
            return 1;
        }
        return Math.min(max, 5);
    }

    private String listAnswer(String language,
                              ChatQueryPlan plan,
                              List<JobContext> displayed,
                              int target,
                              List<RelaxedFilter> relaxedFilters) {
        boolean en = "en".equals(language);
        List<String> filters = filterLabels(plan, language, relaxedFilters);
        List<String> relaxedLabels = relaxedFilterLabels(plan, relaxedFilters, language);
        String filterSuffix = filters.isEmpty()
                ? ""
                : " (" + String.join(", ", filters) + ").";
        if (displayed.isEmpty()) {
            if ("internship".equalsIgnoreCase(plan.jobType())) {
                return en
                        ? "Internship jobs are not supported in the current data. You can try full-time, part-time, freelance or contract roles."
                        : "Hiện dữ liệu chưa hỗ trợ loại hình thực tập/internship. Bạn có thể thử full-time, part-time, freelance hoặc contract.";
            }
            if (filters.isEmpty()) {
                return en
                        ? "I could not find any public job matching your question."
                        : "Tôi chưa tìm thấy tin tuyển dụng công khai nào phù hợp với câu hỏi của bạn.";
            }
            return (en
                    ? "I could not find any public job matching these filters"
                    : "Hiện không có tin tuyển dụng công khai nào phù hợp với bộ lọc")
                    + filterSuffix;
        }

        StringBuilder builder = new StringBuilder();
        if (en) {
            if (plan.sortMode() == SortMode.SALARY_DESC) {
                builder.append(plan.explicitLimitRequested()
                        ? "Top " + displayed.size() + " highest-paying jobs"
                        : "Highest-paying job");
            } else if (plan.sortMode() == SortMode.SALARY_ASC) {
                builder.append(plan.explicitLimitRequested()
                        ? "Top " + displayed.size() + " lowest-paying jobs"
                        : "Lowest-paying job");
            } else if (plan.explicitLimitRequested()) {
                builder.append(displayed.size() + " newest jobs");
            } else {
                builder.append("Matching jobs");
            }
        } else {
            if (plan.sortMode() == SortMode.SALARY_DESC) {
                builder.append(plan.explicitLimitRequested()
                        ? "Top " + displayed.size() + " tin tuyển dụng lương cao nhất"
                        : "Tin tuyển dụng có mức lương cao nhất");
            } else if (plan.sortMode() == SortMode.SALARY_ASC) {
                builder.append(plan.explicitLimitRequested()
                        ? "Top " + displayed.size() + " tin tuyển dụng lương thấp nhất"
                        : "Tin tuyển dụng có mức lương thấp nhất");
            } else if (plan.explicitLimitRequested()) {
                builder.append(displayed.size() + " tin tuyển dụng mới nhất");
            } else {
                builder.append("Danh sách tin tuyển dụng phù hợp");
            }
        }
        if (!filters.isEmpty()) {
            builder.append(" (").append(String.join(", ", filters)).append(')');
        }
        builder.append(":\n");
        if (!relaxedLabels.isEmpty()) {
            builder.append(en
                    ? "No exact match; relaxed filters: " + String.join(", ", relaxedLabels)
                            + ". Showing broader results.\n"
                    : "Không có kết quả khớp chính xác; đã nới điều kiện: "
                            + String.join(", ", relaxedLabels)
                            + ". Dưới đây là kết quả gần nhất.\n");
        }
        for (JobContext job : displayed) {
            builder.append(describeListJob(language, job)).append('\n');
        }
        if (displayed.size() < target) {
            builder.append(en
                    ? "Only " + displayed.size() + " matching job(s) are available."
                    : "Chỉ có " + displayed.size() + " tin phù hợp trong dữ liệu hiện có.");
        }
        return builder.toString().trim();
    }

    private String describeListJob(String language, JobContext job) {
        String line = describeJob(language, job);
        if (job.tags() != null && !job.tags().isEmpty()) {
            line += ("en".equals(language) ? ", skills " : ", kỹ năng ") + String.join(", ", job.tags());
        }
        return line;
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
            appendSalaryStats(answer, outcome.salaryStats(), en);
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
        appendSalaryStats(answer, outcome.salaryStats(), en);
        return answer.toString().trim();
    }

    private void appendSalaryStats(StringBuilder answer, List<SalaryStats> salaryStats, boolean en) {
        if (salaryStats == null || salaryStats.isEmpty()) {
            return;
        }
        answer.append('\n')
                .append(en ? "Salary statistics (by currency):" : "Thống kê mức lương (theo tiền tệ):")
                .append('\n');
        for (SalaryStats stats : salaryStats) {
            String currency = hasText(stats.currency())
                    ? stats.currency()
                    : (en ? "Unspecified" : "Không xác định");
            answer.append("- ")
                    .append(currency)
                    .append(": ")
                    .append(stats.jobCount())
                    .append(en ? (stats.jobCount() == 1 ? " job" : " jobs") : " tin")
                    .append(en ? " with salary, min " : " có lương, thấp nhất ")
                    .append(formatAmount(stats.minSalary()))
                    .append(en ? ", max " : ", cao nhất ")
                    .append(formatAmount(stats.maxSalary()))
                    .append(en ? ", average " : ", trung bình ")
                    .append(formatAmount(stats.avgSalary()))
                    .append('\n');
        }
    }

    private List<String> filterLabels(ChatQueryPlan plan, String language) {
        return filterLabels(plan, language, List.of());
    }

    private List<String> filterLabels(ChatQueryPlan plan,
                                      String language,
                                      List<RelaxedFilter> relaxedFilters) {
        boolean en = "en".equals(language);
        List<String> parts = new ArrayList<>();
        if (plan.companyName() != null && !relaxedFilters.contains(RelaxedFilter.COMPANY)) {
            parts.add((en ? "company " : "công ty ") + plan.companyName());
        }
        if (plan.categoryName() != null) {
            parts.add((en ? "category " : "danh mục ") + plan.categoryName());
        }
        if (plan.tagNames() != null && !plan.tagNames().isEmpty()) {
            parts.add((en ? "skills " : "kỹ năng ") + String.join(", ", plan.tagNames()));
        }
        if (plan.jobType() != null && !relaxedFilters.contains(RelaxedFilter.JOB_TYPE)) {
            parts.add((en ? "type " : "hình thức ") + promptBuilder.formatJobType(plan.jobType()));
        }
        if (plan.locationName() != null && !relaxedFilters.contains(RelaxedFilter.LOCATION)) {
            parts.add((en ? "location " : "địa điểm ") + plan.locationName());
        }
        if (!relaxedFilters.contains(RelaxedFilter.SALARY)) {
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
        }
        return parts;
    }

    private List<String> relaxedFilterLabels(ChatQueryPlan plan,
                                             List<RelaxedFilter> relaxedFilters,
                                             String language) {
        if (relaxedFilters == null || relaxedFilters.isEmpty()) {
            return List.of();
        }
        boolean en = "en".equals(language);
        List<String> parts = new ArrayList<>();
        for (RelaxedFilter filter : relaxedFilters) {
            switch (filter) {
                case LOCATION -> parts.add(plan != null && hasText(plan.locationName())
                        ? (en ? "location " : "địa điểm ") + plan.locationName()
                        : (en ? "location" : "địa điểm"));
                case SALARY -> {
                    if (plan != null && plan.criteria() != null && hasText(plan.criteria().currency())) {
                        parts.add((en ? "currency " : "tiền tệ ") + plan.criteria().currency());
                    }
                    if (plan != null && plan.salaryMin() != null && plan.salaryMax() != null) {
                        parts.add((en ? "salary " : "lương ")
                                + formatAmount(plan.salaryMin()) + " - " + formatAmount(plan.salaryMax()));
                    } else if (plan != null && plan.salaryMin() != null) {
                        parts.add(en ? "salary from " + formatAmount(plan.salaryMin())
                                : "lương từ " + formatAmount(plan.salaryMin()));
                    } else if (plan != null && plan.salaryMax() != null) {
                        parts.add(en ? "salary up to " + formatAmount(plan.salaryMax())
                                : "lương tối đa " + formatAmount(plan.salaryMax()));
                    } else if (parts.stream().noneMatch(part -> part.startsWith(en ? "currency " : "tiền tệ "))) {
                        parts.add(en ? "salary" : "mức lương");
                    }
                }
                case COMPANY -> parts.add(plan != null && hasText(plan.companyName())
                        ? (en ? "company " : "công ty ") + plan.companyName()
                        : (en ? "company" : "công ty"));
                case JOB_TYPE -> parts.add(plan != null && hasText(plan.jobType())
                        ? (en ? "type " : "hình thức ") + promptBuilder.formatJobType(plan.jobType())
                        : (en ? "employment type" : "hình thức làm việc"));
            }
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

    private SanitizedAnswer sanitizeAnswer(String rawAnswer,
                                           String language,
                                           List<JobContext> jobs,
                                           RetrievalOutcome outcome,
                                           boolean detailContext) {
        if (rawAnswer == null || rawAnswer.isBlank()) {
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "empty_answer");
        }
        String answer = rawAnswer.trim();
        if (looksLikeRawDump(answer)) {
            log.warn("Chat provider returned raw job-context format; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "raw_dump");
        }
        if (looksLikePromptLeak(answer)) {
            log.warn("Chat provider leaked prompt/context sections; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "prompt_leak");
        }
        if (looksLikeUrlLeak(answer)) {
            log.warn("Chat provider returned raw or markdown URL; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "url_leak");
        }
        if (looksLikeDisallowedFormatting(answer)) {
            log.warn("Chat provider returned disallowed markdown/HTML formatting; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "disallowed_format");
        }
        if (looksLikeChineseAnswer(answer)) {
            log.warn("Chat provider returned Chinese text; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "language_leak");
        }
        if (looksLikeRemoteLocationAnswer(answer)) {
            log.warn("Chat provider described location as Remote; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "remote_location");
        }
        if (!jobs.isEmpty() && looksLikeNotFoundAnswer(answer)) {
            log.warn("Chat provider denied existing job context; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "not_found_despite_jobs");
        }
        if (!jobs.isEmpty() && looksLikeInventedSalary(answer, jobs)) {
            log.warn("Chat provider returned salary/currency not present in job context; using concise fallback");
            return new SanitizedAnswer(
                    fallbackFor(language, jobs, outcome, detailContext), "invented_salary");
        }
        if (jobs.isEmpty() && looksLikeInventedJobsWhenEmpty(answer)) {
            log.warn("Chat provider invented job/salary data without job context; using concise fallback");
            return new SanitizedAnswer(noJobsAnswer(language), "invented_without_context");
        }
        return new SanitizedAnswer(answer, null);
    }

    private String fallbackFor(String language,
                               List<JobContext> jobs,
                               RetrievalOutcome outcome,
                               boolean detailContext) {
        if (jobs.isEmpty()) {
            return noJobsAnswer(language);
        }
        String summary = summarizeJobs(language, jobs, detailContext);
        if (outcome != null && !outcome.relaxedFilters().isEmpty()) {
            List<String> labels = relaxedFilterLabels(
                    outcome.plan(), outcome.relaxedFilters(), language);
            if (!labels.isEmpty()) {
                String notice = "en".equals(language)
                        ? "No exact match; relaxed filters: " + String.join(", ", labels)
                                + ". Showing broader results.\n"
                        : "Không có kết quả khớp chính xác; đã nới điều kiện: "
                                + String.join(", ", labels)
                                + ". Dưới đây là kết quả gần nhất.\n";
                return notice + summary;
            }
        }
        return summary;
    }

    private boolean looksLikeNotFoundAnswer(String answer) {
        String lower = answer.toLowerCase(Locale.ROOT);
        return lower.contains("không tìm thấy")
                || lower.contains("chưa tìm thấy")
                || lower.contains("không tìm được")
                || lower.contains("chưa tìm được")
                || lower.contains("không đủ thông tin")
                || lower.contains("chưa đủ thông tin")
                || lower.contains("không có thông tin")
                || lower.contains("chưa có thông tin")
                || lower.contains("không có tin")
                || lower.contains("không có job")
                || lower.contains("không có vị trí")
                || lower.contains("không có công việc")
                || lower.contains("không có kết quả")
                || lower.contains("chưa có kết quả")
                || lower.contains("hiện không có tin")
                || lower.contains("hiện chưa có tin")
                || lower.contains("no matching")
                || lower.contains("no public job")
                || lower.contains("no jobs found")
                || lower.contains("no jobs")
                || lower.contains("no results")
                || lower.contains("could not find")
                || lower.contains("couldn't find")
                || lower.contains("cannot find")
                || lower.contains("can't find")
                || lower.contains("did not find")
                || lower.contains("unable to find")
                || lower.contains("not found")
                || lower.contains("not enough information")
                || lower.contains("don't have enough information")
                || lower.contains("do not have enough information")
                || lower.contains("insufficient information")
                || lower.contains("no information")
                || lower.contains("i don't know");
    }

    private boolean looksLikeRemoteLocationAnswer(String answer) {
        return REMOTE_LOCATION_PATTERN.matcher(answer).find();
    }

    private boolean looksLikeUrlLeak(String answer) {
        return URL_LEAK_PATTERN.matcher(answer).find();
    }

    private boolean looksLikeDisallowedFormatting(String answer) {
        return HEADING_LEAK_PATTERN.matcher(answer).find()
                || TABLE_LEAK_PATTERN.matcher(answer).find()
                || CODE_FENCE_PATTERN.matcher(answer).find()
                || HTML_LEAK_PATTERN.matcher(answer).find();
    }

    private boolean looksLikeChineseAnswer(String answer) {
        return CJK_PATTERN.matcher(answer).find();
    }

    private boolean looksLikeInventedSalary(String answer, List<JobContext> jobs) {
        Map<String, List<BigDecimal>> allowed = new LinkedHashMap<>();
        for (JobContext job : jobs) {
            if (job.currency() == null || job.currency().isBlank()) {
                continue;
            }
            String currency = job.currency().trim().toUpperCase(Locale.ROOT);
            List<BigDecimal> values = allowed.computeIfAbsent(currency, key -> new ArrayList<>());
            if (job.salaryMin() != null) {
                values.add(job.salaryMin());
            }
            if (job.salaryMax() != null && (job.salaryMin() == null
                    || job.salaryMax().compareTo(job.salaryMin()) != 0)) {
                values.add(job.salaryMax());
            }
        }
        Matcher range = SALARY_RANGE_CLAIM_PATTERN.matcher(answer);
        while (range.find()) {
            String currency = currencyFromToken(range.group(3));
            BigDecimal first = parseClaimedAmount(range.group(1));
            BigDecimal second = parseClaimedAmount(range.group(2));
            if (first == null || second == null
                    || !isAllowedSalary(currency, first, allowed)
                    || !isAllowedSalary(currency, second, allowed)) {
                return true;
            }
        }
        Matcher prefix = SALARY_PREFIX_CLAIM_PATTERN.matcher(answer);
        while (prefix.find()) {
            BigDecimal value = parseClaimedAmount(prefix.group(2));
            if (value == null || !isAllowedSalary(currencyFromToken(prefix.group(1)), value, allowed)) {
                return true;
            }
        }
        Matcher suffix = SALARY_SUFFIX_CLAIM_PATTERN.matcher(answer);
        while (suffix.find()) {
            BigDecimal value = parseClaimedAmount(suffix.group(1));
            if (value == null || !isAllowedSalary(currencyFromToken(suffix.group(2)), value, allowed)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsSalaryClaim(String answer) {
        return SALARY_RANGE_CLAIM_PATTERN.matcher(answer).find()
                || SALARY_PREFIX_CLAIM_PATTERN.matcher(answer).find()
                || SALARY_SUFFIX_CLAIM_PATTERN.matcher(answer).find();
    }

    private boolean looksLikeInventedJobsWhenEmpty(String answer) {
        if (containsSalaryClaim(answer)) {
            return true;
        }
        String lower = answer.toLowerCase(Locale.ROOT);
        boolean hasListLead = lower.contains("here are some")
                || lower.contains("dưới đây là một số")
                || lower.contains("một số vị trí")
                || lower.contains("some jobs")
                || lower.contains("some positions");
        return hasListLead && (lower.contains("job") || lower.contains("position")
                || lower.contains("vị trí") || lower.contains("công việc") || lower.contains("tuyển dụng"));
    }

    private boolean isAllowedSalary(String currency, BigDecimal value, Map<String, List<BigDecimal>> allowed) {
        List<BigDecimal> values = allowed.get(currency);
        return values != null && values.stream().anyMatch(candidate -> candidate.compareTo(value) == 0);
    }

    private String currencyFromToken(String rawToken) {
        String token = rawToken == null ? "" : rawToken.trim().toLowerCase(Locale.ROOT);
        if (token.contains("vnd") || token.contains("vnđ") || token.contains("₫")
                || token.contains("đô") || token.equals("đ")) {
            return "VND";
        }
        if (token.equals("s$") || token.contains("sgd")) {
            return "SGD";
        }
        if (token.contains("usd") || token.equals("$")) {
            return "USD";
        }
        if (token.contains("eur") || token.equals("€")) {
            return "EUR";
        }
        if (token.contains("jpy") || token.equals("¥")) {
            return "JPY";
        }
        if (token.contains("gbp") || token.equals("£")) {
            return "GBP";
        }
        return token.toUpperCase(Locale.ROOT);
    }

    private BigDecimal parseClaimedAmount(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            if (value.matches("\\d{1,3}(?:[.,]\\d{3})+")) {
                value = value.replace(".", "").replace(",", "");
            } else if (value.matches("\\d+[.,]\\d+")) {
                value = value.replace(",", ".");
            }
            return new BigDecimal(value);
        } catch (NumberFormatException ex) {
            return null;
        }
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

    private record SanitizedAnswer(String text, String reason) {
    }

    private String summarizeJobs(String language, List<JobContext> jobs) {
        return summarizeJobs(language, jobs, false);
    }

    private String summarizeJobs(String language, List<JobContext> jobs, boolean includeDetails) {
        List<JobContext> top = jobs.stream().limit(3).toList();
        StringBuilder builder = new StringBuilder();
        boolean en = "en".equals(language);
        if (en) {
            builder.append(top.size() == 1 ? "A matching job: " : "Some matching jobs:\n");
            for (JobContext job : top) {
                appendSummaryJob(builder, "en", job, includeDetails);
            }
            builder.append("See the source links below for details and HR contact.");
            return builder.toString().trim();
        }
        builder.append(top.size() == 1 ? "Tin phù hợp: " : "Một số tin phù hợp:\n");
        for (JobContext job : top) {
            appendSummaryJob(builder, "vi", job, includeDetails);
        }
        builder.append("Bạn có thể xem chi tiết và liên hệ HR trong tin tuyển dụng bên dưới.");
        return builder.toString().trim();
    }

    private void appendSummaryJob(StringBuilder builder,
                                  String language,
                                  JobContext job,
                                  boolean includeDetails) {
        boolean en = "en".equals(language);
        builder.append(describeJob(language, job)).append('\n');
        if (includeDetails) {
            String description = promptBuilder.nullToEmpty(job.description());
            String requirements = promptBuilder.nullToEmpty(job.requirements());
            if (!description.isBlank() || !requirements.isBlank()) {
                builder.append("  ").append(description);
                if (!requirements.isBlank()) {
                    builder.append(en ? " Requirements: " : " Yêu cầu: ").append(requirements);
                }
                builder.append('\n');
            }
        }
        appendContactsIfPresent(builder, job, en);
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
