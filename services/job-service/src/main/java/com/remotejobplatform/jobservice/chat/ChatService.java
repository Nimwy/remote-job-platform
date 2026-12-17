package com.remotejobplatform.jobservice.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.remotejobplatform.jobservice.chat.ChatPromptBuilder.PromptProfile;
import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatSettingsService.ResolvedChatSettings;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.dto.ChatRequest;
import com.remotejobplatform.jobservice.chat.dto.ChatResponse;
import com.remotejobplatform.jobservice.chat.dto.Citation;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final Pattern CONTEXT_LABEL_PATTERN = Pattern.compile(
            "(?im)(?:^|\\n)\\s*(?:[-•*]\\s*)?(?:Company|Salary|Location|Type|Skills|Description|Requirements"
                    + "|Công ty|Lương|Địa điểm|Hình thức|Kỹ năng|Mô tả|Yêu cầu)\\s*:");

    private final ChatProviderFactory providerFactory;
    private final ChatSettingsService settingsService;
    private final ChatProperties properties;
    private final JobRetrievalService retrievalService;
    private final KnowledgeService knowledgeService;
    private final ChatPromptBuilder promptBuilder = new ChatPromptBuilder();

    public ChatService(ChatProviderFactory providerFactory,
                       ChatSettingsService settingsService,
                       ChatProperties properties,
                       JobRetrievalService retrievalService,
                       KnowledgeService knowledgeService) {
        this.providerFactory = providerFactory;
        this.settingsService = settingsService;
        this.properties = properties;
        this.retrievalService = retrievalService;
        this.knowledgeService = knowledgeService;
    }

    public ChatResponse chat(ChatRequest request) {
        String language = ChatLanguageDetector.detect(request.message(), request.locale());
        List<Message> history = buildHistory(request);

        boolean followUp = ChatQueryAnalyzer.isFollowUpReference(request.message());
        List<JobContext> jobs = List.of();
        if (followUp) {
            try {
                jobs = resolveReferencedJobs(request, properties.getMaxJobs());
                if (jobs.isEmpty()) {
                    jobs = retrievalService.retrieveDetailedFromText(request.message(), properties.getMaxJobs());
                }
            } catch (RuntimeException ex) {
                log.warn("Follow-up job retrieval failed: {}", ex.getMessage());
            }
        } else {
            try {
                jobs = retrievalService.retrieve(request.message(), properties.getMaxJobs());
            } catch (RuntimeException ex) {
                log.warn("Job retrieval failed: {}", ex.getMessage());
            }
        }

        List<Citation> citations = jobs.stream()
                .map(job -> new Citation(job.id(), job.title(), job.url()))
                .toList();
        ResolvedChatSettings resolved;
        try {
            resolved = settingsService.resolve();
        } catch (RuntimeException ex) {
            log.warn("Chat settings resolution failed: {}", ex.getMessage());
            resolved = new ResolvedChatSettings("stub", null);
        }
        ChatProviderConfig providerConfig = resolved.config();
        String activeProvider = providerConfig != null
                ? providerConfig.provider()
                : properties.getProvider();
        PromptProfile profile = promptBuilder.profileForProvider(activeProvider);
        List<String> addons = new ArrayList<>();
        if (ChatQueryAnalyzer.isComparison(request.message())) {
            addons.add(promptBuilder.comparisonAddon(profile, language));
        }
        if (followUp) {
            addons.add(promptBuilder.followUpAddon(profile, language));
        }
        String intentAddon = addons.isEmpty() ? null : String.join("\n\n", addons);
        String systemPrompt = promptBuilder.build(
                profile,
                language,
                knowledgeService.knowledge(),
                jobs,
                intentAddon
        );
        ChatProvider provider = providerFactory.providerFor(providerConfig);

        try {
            String rawAnswer = provider.complete(systemPrompt, history);
            String answer = sanitizeAnswer(rawAnswer, language, jobs);
            return new ChatResponse(answer, citations, false);
        } catch (ChatProviderException ex) {
            log.warn("Chat provider failed: {}", ex.getMessage());
            return new ChatResponse(fallbackAnswer(language), citations, true);
        }
    }

    private List<Message> buildHistory(ChatRequest request) {
        List<Message> messages = new ArrayList<>();
        if (request.history() != null) {
            int max = Math.max(0, properties.getMaxHistory());
            List<ChatRequest.HistoryMessage> incoming = request.history();
            int start = Math.max(0, incoming.size() - max);
            for (ChatRequest.HistoryMessage item : incoming.subList(start, incoming.size())) {
                messages.add(new Message(item.role(), item.content()));
            }
        }
        messages.add(new Message("user", request.message().trim()));
        return messages;
    }

    private List<JobContext> resolveReferencedJobs(ChatRequest request, int maxJobs) {
        List<ChatRequest.HistoryMessage> history = request.history();
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        ChatRequest.HistoryMessage lastAssistant = null;
        for (int index = history.size() - 1; index >= 0; index--) {
            ChatRequest.HistoryMessage message = history.get(index);
            if ("assistant".equals(message.role())) {
                lastAssistant = message;
                break;
            }
        }
        if (lastAssistant == null) {
            return List.of();
        }
        List<ChatRequest.HistoryCitation> citations = lastAssistant.citations();
        if (citations != null && !citations.isEmpty()) {
            List<Long> ids = citations.stream()
                    .map(ChatRequest.HistoryCitation::id)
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
            }
            builder.append("See the source links below for details and HR contact.");
            return builder.toString().trim();
        }
        builder.append(top.size() == 1 ? "Tin phù hợp: " : "Một số tin phù hợp:\n");
        for (JobContext job : top) {
            builder.append(describeJob("vi", job)).append('\n');
        }
        builder.append("Bạn có thể xem chi tiết và liên hệ HR trong tin tuyển dụng bên dưới.");
        return builder.toString().trim();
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
