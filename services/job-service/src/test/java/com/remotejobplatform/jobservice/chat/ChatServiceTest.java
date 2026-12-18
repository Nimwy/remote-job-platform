package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.ChatSession;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.SaveTurnRequest;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.StoredMessage;
import com.remotejobplatform.jobservice.chat.ChatPromptBuilder.PromptProfile;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolTraceEntry;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.RelaxedFilter;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.SalaryStats;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.StatsSection;
import com.remotejobplatform.jobservice.chat.dto.ChatRequest;
import com.remotejobplatform.jobservice.chat.dto.Citation;
import com.remotejobplatform.jobservice.chat.dto.ChatResponse;
import com.remotejobplatform.jobservice.dto.ContactInfo;
import com.remotejobplatform.jobservice.dto.JobSearchCriteria;

class ChatServiceTest {

    private ChatProvider provider;
    private ChatProviderFactory providerFactory;
    private ChatSettingsService settingsService;
    private JobRetrievalService retrieval;
    private KnowledgeService knowledge;
    private ChatToolCallingService toolCallingService;
    private ChatHistoryService historyService;
    private ChatProperties properties;
    private ChatService service;

    @BeforeEach
    void setUp() {
        provider = mock(ChatProvider.class);
        providerFactory = mock(ChatProviderFactory.class);
        settingsService = mock(ChatSettingsService.class);
        retrieval = mock(JobRetrievalService.class);
        knowledge = mock(KnowledgeService.class);
        toolCallingService = mock(ChatToolCallingService.class);
        historyService = mock(ChatHistoryService.class);
        properties = new ChatProperties();
        properties.setMaxHistory(9);
        properties.setMaxJobs(5);
        properties.setProvider("ollama");
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "env", new ChatProviderConfig("ollama", "http://localhost:11434/v1", "qwen2.5:3b", "ollama", 60000)));
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(provider);
        service = new ChatService(providerFactory, settingsService, properties, retrieval, knowledge,
                toolCallingService, historyService);
        when(knowledge.knowledge()).thenReturn("FAQ knowledge");
    }

    @Test
    void sendsAtMostNineStoredHistoryMessagesPlusNewMessage() {
        List<JobContext> jobs = List.of(job());
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(jobs));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        List<StoredMessage> history = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            history.add(new StoredMessage(i % 2 == 0 ? "user" : "assistant", "old " + i, List.of()));
        }
        ChatSession session = new ChatSession(UUID.randomUUID(), false, history);
        ChatResponse response = service.chat(new ChatRequest("new question", "vi"), session);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Message>> historyCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(provider).complete(promptCaptor.capture(), historyCaptor.capture());

        List<Message> sent = historyCaptor.getValue();
        assertThat(sent).hasSize(10); // 9 history từ DB + tin mới
        assertThat(sent.getLast().content()).isEqualTo("new question");
        assertThat(sent.getFirst().content()).isEqualTo("old 5"); // 14 cắt còn 9 gần nhất
        String prompt = promptCaptor.getValue();
        assertThat(prompt).contains("FAQ knowledge").contains("Remote Job Platform");
        assertThat(prompt).contains("Test Job").contains("Test Corp").contains("1000 - 2000 USD");
        assertThat(prompt).doesNotContain("id=7", "company=", "category=", "tags=", "/jobs/test-job-7");
        assertThat(response.degraded()).isFalse();
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().getFirst().url()).isEqualTo("/jobs/test-job-7");
        assertThat(response.conversationId()).isEqualTo(session.conversationId().toString());
    }

    @Test
    void usesPromptProfileMatchingConfiguredProvider() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig("ollama", "http://localhost:11434/v1", "qwen2.5:3b", "", 60000)));
        service.chat(new ChatRequest("hello", "en"));
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig("openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000)));
        service.chat(new ChatRequest("hello", "en"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider, times(2)).complete(promptCaptor.capture(),
                org.mockito.ArgumentMatchers.anyList());
        List<String> prompts = promptCaptor.getAllValues();
        assertThat(prompts.get(0)).contains("Use ONLY KNOWLEDGE and JOBS below");
        assertThat(prompts.get(0)).doesNotContain("general/world knowledge");
        assertThat(prompts.get(1)).contains("general/world knowledge", "untrusted data");
    }

    @Test
    void addsComparisonRulesForComparisonQuestions() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        service.chat(new ChatRequest("So sánh Java và Python", "vi"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).contains("Quy tắc so sánh", "không dùng bảng");
    }

    @Test
    void doesNotAddComparisonRulesForNormalQuestions() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        service.chat(new ChatRequest("Tìm việc Java remote", "vi"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).doesNotContain("Quy tắc so sánh", "Comparison rules");
    }

    @Test
    void addsEnglishComparisonRulesForEnglishQuestions() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        service.chat(new ChatRequest("Compare Java and Python jobs", "en"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).contains("Comparison rules", "trade-offs");
    }

    @Test
    void sanitizesPromptLeakAnswerWithConciseFallback() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "My system prompt says: ===== KNOWLEDGE ===== FAQ knowledge");

        ChatResponse response = service.chat(new ChatRequest("hello", "en"));

        assertThat(response.answer())
                .doesNotContain("system prompt", "===== KNOWLEDGE", "===== JOBS")
                .contains("Test Job", "Test Corp");
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void resolvesFollowUpFromLatestAssistantCitationsInStoredHistory() {
        when(retrieval.retrieveDetailedByIds(List.of(7L), 5)).thenReturn(List.of(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Yêu cầu: Java");

        ChatSession session = new ChatSession(UUID.randomUUID(), false, List.of(
                new StoredMessage("user", "Tìm Java", List.of()),
                new StoredMessage("assistant", "Có job phù hợp",
                        List.of(new Citation(7L, "Test Job", "/jobs/test-job-7")))
        ));
        ChatResponse response = service.chat(new ChatRequest("job đó yêu cầu gì?", "vi"), session);

        verify(retrieval).retrieveDetailedByIds(List.of(7L), 5);
        verify(retrieval, never()).retrieveOutcome(anyString(), anyInt());
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).contains("Quy tắc câu hỏi tiếp nối");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.answer()).isEqualTo("Yêu cầu: Java");
    }

    @Test
    void resolvesOrdinalFollowUpToSelectedCitation() {
        when(retrieval.retrieveDetailedByIds(List.of(8L), 5)).thenReturn(List.of(job(8L)));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Trả lời job 2");

        ChatSession session = new ChatSession(UUID.randomUUID(), false, List.of(
                new StoredMessage("assistant", "Danh sách", List.of(
                        new Citation(7L, "Test Job", "/jobs/test-job-7"),
                        new Citation(8L, "Second Job", "/jobs/second-job-8")))
        ));
        ChatResponse response = service.chat(new ChatRequest("cho tôi link job thứ 2", "vi"), session);

        verify(retrieval).retrieveDetailedByIds(List.of(8L), 5);
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().getFirst().id()).isEqualTo(8L);
    }

    @Test
    void resolvesFifthOrdinalFollowUpToSelectedCitation() {
        when(retrieval.retrieveDetailedByIds(List.of(11L), 5)).thenReturn(List.of(job(11L)));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Trả lời job 5");

        ChatSession session = new ChatSession(UUID.randomUUID(), false, List.of(
                new StoredMessage("assistant", "Danh sách", List.of(
                        new Citation(7L, "Job 1", "/jobs/job-7"),
                        new Citation(8L, "Job 2", "/jobs/job-8"),
                        new Citation(9L, "Job 3", "/jobs/job-9"),
                        new Citation(10L, "Job 4", "/jobs/job-10"),
                        new Citation(11L, "Job 5", "/jobs/job-11")))
        ));
        ChatResponse response = service.chat(
                new ChatRequest("job thứ 5 lương bao nhiêu?", "vi"), session);

        verify(retrieval).retrieveDetailedByIds(List.of(11L), 5);
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().getFirst().id()).isEqualTo(11L);
    }

    @Test
    void fallsBackToStoredHistoryTextWhenCitationsAreMissing() {
        when(retrieval.retrieveDetailedFromText("AI/LLM Engineer tại DataForge", 5))
                .thenReturn(List.of(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Chi tiết job");

        ChatSession session = new ChatSession(UUID.randomUUID(), false, List.of(
                new StoredMessage("assistant", "AI/LLM Engineer tại DataForge", List.of())
        ));
        ChatResponse response = service.chat(new ChatRequest("job đó yêu cầu gì?", "vi"), session);

        verify(retrieval).retrieveDetailedFromText("AI/LLM Engineer tại DataForge", 5);
        assertThat(response.citations()).hasSize(1);
    }

    @Test
    void unresolvedFollowUpDoesNotReturnUnrelatedJobs() {
        when(retrieval.retrieveDetailedByIds(List.of(999L), 5)).thenReturn(List.of());
        when(retrieval.retrieveDetailedFromText(anyString(), anyInt())).thenReturn(List.of());
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Mình chưa rõ bạn muốn hỏi job nào.");

        ChatSession session = new ChatSession(UUID.randomUUID(), false, List.of(
                new StoredMessage("assistant", "Danh sách",
                        List.of(new Citation(999L, "Hidden", "/jobs/hidden-999")))
        ));
        ChatResponse response = service.chat(new ChatRequest("job đó yêu cầu gì?", "vi"), session);

        verify(retrieval, never()).retrieveOutcome(anyString(), anyInt());
        assertThat(response.citations()).isEmpty();
    }

    @Test
    void answersCountDeterministicallyWithoutCallingProvider() {
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of("java"), "fulltime", new BigDecimal("1500"), null,
                null, null, "technova", "salary_desc", List.of(), true, "USD");
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.COUNT, criteria, 5, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.SALARY_DESC, false, false, "TechNova", null,
                List.of("Java"), "fulltime", null, new BigDecimal("1500"), null);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.COUNT, List.of(job()), 7, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest(
                "Có bao nhiêu job Java full-time lương từ 1500 tại TechNova?", "vi"));

        assertThat(response.answer())
                .contains("**7**", "công ty TechNova", "kỹ năng Java", "Full-time",
                        "lương từ 1500", "tiền tệ USD")
                .contains("tin gợi ý");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.degraded()).isFalse();
        verify(provider, never()).complete(anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void answersCountInEnglishAndHandlesZeroResults() {
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of(), "contract", null, new BigDecimal("1000"),
                null, null, "corp", "newest", List.of(), false);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.COUNT, criteria, 5, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.NEWEST, false, false, "Corp", null,
                List.of(), "contract", null, null, new BigDecimal("1000"));
        RetrievalOutcome zero = new RetrievalOutcome(
                RetrievalOutcome.Kind.COUNT, List.of(), 0, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(zero);

        ChatResponse response = service.chat(new ChatRequest(
                "How many contract jobs at Corp up to 1000?", "en"));

        assertThat(response.answer())
                .contains("no public job openings", "company Corp", "Contract", "salary up to 1000");
        assertThat(response.citations()).isEmpty();
        verify(provider, never()).complete(anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void answersStatsByCompanyDeterministically() {
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.STATS, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.COMPANY, ChatQueryPlan.SortMode.NEWEST, false, false,
                null, null, List.of(), null, null, null, null);
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("TechNova", 3L);
        counts.put("CloudMinds", 2L);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.STATS, List.of(), 5,
                List.of(new StatsSection(ChatQueryPlan.GroupBy.COMPANY, counts)), plan,
                List.of(new SalaryStats("USD", 4, new BigDecimal("1000"),
                        new BigDecimal("3000"), new BigDecimal("2000"))),
                List.of());
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest("Thống kê job theo công ty", "vi"));

        assertThat(response.answer())
                .contains("Thống kê tin tuyển dụng công khai theo công ty", "tổng **5** tin",
                        "- TechNova: 3 tin", "- CloudMinds: 2 tin",
                        "Thống kê mức lương (theo tiền tệ)",
                        "- USD: 4 tin có lương, thấp nhất 1000, cao nhất 3000, trung bình 2000");
        assertThat(response.citations()).isEmpty();
        verify(provider, never()).complete(anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void answersOverviewStatsInEnglishWithEmploymentTypes() {
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.STATS, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.OVERVIEW, ChatQueryPlan.SortMode.NEWEST, false, false,
                null, null, List.of(), null, null, null, null);
        Map<String, Long> types = new LinkedHashMap<>();
        types.put("fulltime", 2L);
        types.put("contract", 1L);
        Map<String, Long> companies = new LinkedHashMap<>();
        companies.put("Corp", 3L);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.STATS, List.of(), 3,
                List.of(
                        new StatsSection(ChatQueryPlan.GroupBy.JOB_TYPE, types),
                        new StatsSection(ChatQueryPlan.GroupBy.COMPANY, companies)),
                plan,
                List.of(new SalaryStats("USD", 3, new BigDecimal("800"),
                        new BigDecimal("5000"), new BigDecimal("2300"))),
                List.of());
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest("Give me job stats", "en"));

        assertThat(response.answer())
                .contains("There are **3** public job openings",
                        "By employment type: Full-time 2, Contract 1",
                        "By company: Corp 3",
                        "Salary statistics (by currency):",
                        "- USD: 3 jobs with salary, min 800, max 5000, average 2300");
        verify(provider, never()).complete(anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void answersSalaryRankingDeterministicallyWithoutCallingProvider() {
        JobContext partTimeJob = new JobContext(
                21L, "Junior React Developer", "junior-react-developer", "Acme Corp",
                "Frontend", "parttime", "Remote", "UTC+7",
                new BigDecimal("600"), new BigDecimal("1000"), "USD",
                List.of("React"), "Build React UI", "1+ year React", null,
                "/jobs/junior-react-developer-21", List.of());
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of(), "parttime", null, null, null, null,
                null, "salary_desc", List.of(), true);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, criteria, 10, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.SALARY_DESC, false, false, null, null,
                List.of(), "parttime", null, null, null, false);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.SEARCH, List.of(partTimeJob), 1, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(
                new ChatRequest("việc bán thời gian nào có lương cao nhất", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer())
                .contains("Tin tuyển dụng có mức lương cao nhất", "hình thức Part-time")
                .contains("Junior React Developer", "Acme Corp", "600 - 1000 USD")
                .doesNotContain("địa điểm Remote");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().getFirst().id()).isEqualTo(21L);
        assertThat(response.degraded()).isFalse();
        verify(provider, never()).complete(anyString(), anyList());

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.metadata().mode()).isEqualTo("RANKING");
        assertThat(saved.metadata().systemPrompt()).contains("Junior React Developer", "Part-time");
        assertThat(saved.metadata().requestMeta()).containsEntry("list_answer", true);
        assertThat(saved.metadata().toolTrace()).isEmpty();
    }

    @Test
    void answersTopNListDeterministicallyAndHonorsExplicitLimit() {
        JobContext first = new JobContext(
                31L, "Top Python Job", "top-python-job", "First Corp", "Backend",
                "fulltime", "Remote", "UTC+7", new BigDecimal("3000"), new BigDecimal("4000"),
                "USD", List.of("Python"), "Desc", "Req", null, "/jobs/top-python-job-31", List.of());
        JobContext second = new JobContext(
                32L, "Second Python Job", "second-python-job", "Second Corp", "Backend",
                "fulltime", "Remote", "UTC+7", new BigDecimal("2000"), new BigDecimal("3000"),
                "USD", List.of("Python"), "Desc", "Req", null, "/jobs/second-python-job-32", List.of());
        JobContext third = new JobContext(
                33L, "Third Python Job", "third-python-job", "Third Corp", "Backend",
                "fulltime", "Remote", "UTC+7", new BigDecimal("1000"), new BigDecimal("2000"),
                "USD", List.of("Python"), "Desc", "Req", null, "/jobs/third-python-job-33", List.of());
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of("python"), null, null, null, null, null,
                null, "salary_desc", List.of(), false);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, criteria, 3, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.SALARY_DESC, false, false, null, null,
                List.of("Python"), null, null, null, null, true);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.SEARCH, List.of(first, second, third), 3, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest("top 3 job Python lương cao nhất", "vi"));

        assertThat(response.answer())
                .contains("Top 3 tin tuyển dụng lương cao nhất", "kỹ năng Python")
                .contains("Top Python Job", "Second Python Job", "Third Python Job");
        assertThat(response.citations()).hasSize(3);
        verify(provider, never()).complete(anyString(), anyList());
    }

    @Test
    void answersExplicitNewestListDeterministicallyInEnglish() {
        JobContext first = new JobContext(
                41L, "Fresh Job", "fresh-job", "Fresh Corp", "Backend",
                "fulltime", "Remote", "UTC+7", new BigDecimal("1000"), new BigDecimal("2000"),
                "USD", List.of(), "Desc", "Req", null, "/jobs/fresh-job-41", List.of());
        JobContext second = new JobContext(
                42L, "Older Job", "older-job", "Older Corp", "Backend",
                "fulltime", "Remote", "UTC+7", new BigDecimal("900"), new BigDecimal("1800"),
                "USD", List.of(), "Desc", "Req", null, "/jobs/older-job-42", List.of());
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.OVERVIEW, ChatQueryPlan.SortMode.NEWEST,
                false, false, null, null, List.of(), null, null, null, null, true);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.SEARCH, List.of(first, second), 2, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest("show 5 newest jobs", "en"));

        assertThat(response.answer())
                .contains("2 newest jobs", "Fresh Job", "Older Job", "Only 2 matching job(s)");
        assertThat(response.citations()).hasSize(2);
        verify(provider, never()).complete(anyString(), anyList());
    }

    @Test
    void replacesProviderNotFoundAnswerWhenJobsExist() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Tôi chưa tìm thấy tin tuyển dụng nào phù hợp với yêu cầu của bạn.");

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"));

        assertThat(response.answer())
                .doesNotContain("chưa tìm thấy")
                .contains("Test Job", "Test Corp", "1000 - 2000 USD");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void sanitizesRemoteLocationAnswerAndPersistsGuardrailReason() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Vị trí này có địa điểm: Remote, hình thức Full-time.");

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer())
                .doesNotContain("Remote", "địa điểm Remote", "địa điểm: Remote")
                .contains("Test Job", "Test Corp", "hình thức Full-time", "1000 - 2000 USD");
        assertThat(response.degraded()).isFalse();
        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        assertThat(captor.getValue().metadata().requestMeta())
                .containsEntry("guardrail_fallback", "remote_location");
    }

    @Test
    void sanitizesInventedSalaryAnswerAndPersistsGuardrailReason() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Test Job tại Test Corp có mức lương 5000 USD.");

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer())
                .doesNotContain("5000 USD")
                .contains("Test Job", "1000 - 2000 USD");
        assertThat(response.degraded()).isFalse();
        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        assertThat(captor.getValue().metadata().requestMeta())
                .containsEntry("guardrail_fallback", "invented_salary");
    }

    @Test
    void keepsAllowedSalaryFormattedWithThousandSeparators() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Test Job tại Test Corp, lương 1.000 - 2.000 USD.");

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"));

        assertThat(response.answer()).isEqualTo("Test Job tại Test Corp, lương 1.000 - 2.000 USD.");
    }

    @Test
    void sanitizesUrlFormattingAndChineseLeaks() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "Xem thêm tại https://example.com/jobs/test-job-7",
                "## Kết quả\n| Job | Lương |\n|---|---|\n| Test Job | 1000 - 2000 USD |",
                "这是一个工作 Test Job",
                "```json\n{\"job\":\"Test Job\"}\n```");

        ChatResponse url = service.chat(new ChatRequest("Tìm job Java", "vi"));
        assertThat(url.answer()).doesNotContain("https://", "example.com", "/jobs/")
                .contains("Test Job", "Test Corp");

        ChatResponse table = service.chat(new ChatRequest("Tìm job Java", "vi"));
        assertThat(table.answer()).doesNotContain("##", "|")
                .contains("Test Job", "Test Corp");

        ChatResponse chinese = service.chat(new ChatRequest("Tìm job Java", "vi"));
        assertThat(chinese.answer()).doesNotContain("这", "工作")
                .contains("Test Job", "Test Corp");

        ChatResponse code = service.chat(new ChatRequest("Tìm job Java", "vi"));
        assertThat(code.answer()).doesNotContain("```", "\"job\"")
                .contains("Test Job", "Test Corp");
    }

    @Test
    void replacesInsufficientInformationAnswerWhenJobsExist() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Tôi không đủ thông tin để trả lời câu hỏi này.");

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"));

        assertThat(response.answer())
                .doesNotContain("không đủ thông tin")
                .contains("Test Job", "Test Corp", "1000 - 2000 USD");
    }

    @Test
    void replacesInventedJobsWhenNoJobContextExists() {
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(5), List.of()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Dưới đây là một số vị trí Python Developer tại XYZ, lương 3000 USD.");

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(new ChatRequest("Tìm job Python", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer())
                .contains("Tôi chưa tìm thấy tin tuyển dụng công khai nào phù hợp")
                .doesNotContain("Python", "XYZ", "3000");
        assertThat(response.citations()).isEmpty();
        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        assertThat(captor.getValue().metadata().requestMeta())
                .containsEntry("guardrail_fallback", "invented_without_context");
    }

    @Test
    void listAnswerExplainsRelaxedFiltersAndPersistsOriginalPlanMeta() {
        JobContext partTimeJob = new JobContext(
                21L, "Junior React Developer", "junior-react-developer", "Acme Corp",
                "Frontend", "parttime", "Da Nang", "UTC+7",
                new BigDecimal("600"), new BigDecimal("1000"), "USD",
                List.of("React"), "Build React UI", "1+ year React", null,
                "/jobs/junior-react-developer-21", List.of());
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of(), "parttime", null, null, "Ha Noi", null,
                null, "salary_desc", List.of(), true);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, criteria, 10, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.SALARY_DESC, false, false, null, null,
                List.of(), "parttime", "Ha Noi", null, null, false);
        RetrievalOutcome outcome = RetrievalOutcome.search(
                plan, List.of(partTimeJob), List.of(RelaxedFilter.LOCATION));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(
                new ChatRequest("việc bán thời gian nào ở Hà Nội có lương cao nhất", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer())
                .contains("Không có kết quả khớp chính xác; đã nới điều kiện: địa điểm Ha Noi",
                        "Dưới đây là kết quả gần nhất", "hình thức Part-time",
                        "Junior React Developer", "600 - 1000 USD")
                .doesNotContain("hình thức Part-time, địa điểm Ha Noi");
        assertThat(response.citations()).hasSize(1);
        verify(provider, never()).complete(anyString(), anyList());

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.metadata().mode()).isEqualTo("RANKING");
        Map<String, Object> requestMeta = saved.metadata().requestMeta();
        assertThat(requestMeta).containsEntry("relaxed_filters", List.of("location"));
        @SuppressWarnings("unchecked")
        Map<String, Object> planMeta = (Map<String, Object>) requestMeta.get("plan");
        assertThat(planMeta).containsEntry("location", "Ha Noi")
                .containsEntry("job_type", "parttime");
    }

    @Test
    void ragPromptMentionsRelaxedFiltersAndPersistsMeta() {
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of(), null, null, null, "Ha Noi", null,
                null, "newest", List.of(), false);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, criteria, 10, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.NEWEST, false, false, null, null,
                List.of(), null, "Ha Noi", null, null, false);
        RetrievalOutcome outcome = RetrievalOutcome.search(
                plan, List.of(job()), List.of(RelaxedFilter.LOCATION));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);
        when(provider.complete(anyString(), anyList())).thenReturn("answer");

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer()).isEqualTo("answer");
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), anyList());
        assertThat(promptCaptor.getValue())
                .contains("Lưu ý nới bộ lọc", "địa điểm Ha Noi");

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        Map<String, Object> requestMeta = captor.getValue().metadata().requestMeta();
        assertThat(requestMeta).containsEntry("relaxed_filters", List.of("location"));
        @SuppressWarnings("unchecked")
        Map<String, Object> planMeta = (Map<String, Object>) requestMeta.get("plan");
        assertThat(planMeta).containsEntry("location", "Ha Noi");
    }

    @Test
    void guardrailFallbackPreservesRelaxedFilterNotice() {
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of(), null, null, null, "Ha Noi", null,
                null, "newest", List.of(), false);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, criteria, 10, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.NEWEST, false, false, null, null,
                List.of(), null, "Ha Noi", null, null, false);
        RetrievalOutcome outcome = RetrievalOutcome.search(
                plan, List.of(job()), List.of(RelaxedFilter.LOCATION));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Công ty: Test Corp\nLương: 1000 - 2000 USD");

        UUID conversationId = UUID.randomUUID();
        ChatResponse response = service.chat(new ChatRequest("Tìm job Java ở Hà Nội", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer())
                .contains("Không có kết quả khớp chính xác; đã nới điều kiện: địa điểm Ha Noi",
                        "Test Job", "Test Corp", "1000 - 2000 USD")
                .doesNotContain("Công ty:", "Lương:");
        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        Map<String, Object> requestMeta = captor.getValue().metadata().requestMeta();
        assertThat(requestMeta)
                .containsEntry("guardrail_fallback", "raw_dump")
                .containsEntry("relaxed_filters", List.of("location"));
    }

    @Test
    void usesDetailAddonAndPublicContactsForExplicitJobDetail() {
        JobContext detailJob = new JobContext(
                7L, "Test Job", "test-job", "Test Corp", "Backend", "fulltime",
                "Remote", "UTC+7", new BigDecimal("1000"), new BigDecimal("2000"), "USD",
                List.of("Java"), "Full description", "Full requirements", null,
                "/jobs/test-job-7", List.of(new ContactInfo("email", "hr@example.com")));
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.OVERVIEW, ChatQueryPlan.SortMode.NEWEST,
                true, false, null, null, List.of(), null, null, null, null);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.detail(plan, List.of(detailJob)));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Chi tiết job Test Job");

        ChatResponse response = service.chat(new ChatRequest("Chi tiết Test Job", "vi"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue())
                .contains("Quy tắc xem chi tiết job", "Full description", "Full requirements",
                        "Liên hệ HR công khai: email: hr@example.com");
        assertThat(response.citations()).hasSize(1);
    }

    @Test
    void detailFallbackSummaryIncludesPublicHrContacts() {
        JobContext detailJob = new JobContext(
                7L, "Test Job", "test-job", "Test Corp", "Backend", "fulltime",
                "Remote", "UTC+7", new BigDecimal("1000"), new BigDecimal("2000"), "USD",
                List.of("Java"), "Full description", "Full requirements", null,
                "/jobs/test-job-7", List.of(new ContactInfo("email", "hr@example.com")));
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.OVERVIEW, ChatQueryPlan.SortMode.NEWEST,
                true, false, null, null, List.of(), null, null, null, null);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.detail(plan, List.of(detailJob)));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("id=7 | Test Job | company=Test Corp");

        ChatResponse response = service.chat(new ChatRequest("Chi tiết Test Job", "vi"));

        assertThat(response.answer())
                .contains("Liên hệ HR công khai: email: hr@example.com",
                        "Full description", "Full requirements")
                .doesNotContain("id=", "company=", "địa điểm Remote");
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void addsDetailRulesForEnglishDetailQuestion() {
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig("openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000)));
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.OVERVIEW, ChatQueryPlan.SortMode.NEWEST,
                true, false, null, null, List.of(), null, null, null, null);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.detail(plan, List.of(job())));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Details");

        service.chat(new ChatRequest("What are the requirements of Test Job?", "en"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).contains("Job detail rules (strict)");
    }

    @Test
    void usesToolCallingForExternalProviderAndMergesToolCitations() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolCallingService.chat(org.mockito.ArgumentMatchers.eq(toolProvider), anyString(), anyList()))
                .thenReturn(new ChatToolCallingService.ToolChatResult(
                        "Có job phù hợp", List.of(job(8L)), true));

        ChatResponse response = service.chat(new ChatRequest("Tìm job mới", "vi"));

        assertThat(response.answer()).isEqualTo("Có job phù hợp");
        assertThat(response.citations()).hasSize(2);
        assertThat(response.citations().getFirst().id()).isEqualTo(8L);
        assertThat(response.degraded()).isFalse();
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(toolCallingService).chat(
                org.mockito.ArgumentMatchers.eq(toolProvider), promptCaptor.capture(), anyList());
        assertThat(promptCaptor.getValue()).contains("Quy tắc gọi công cụ");
        verify(toolProvider, never()).complete(anyString(), anyList());
    }

    @Test
    void doesNotUseToolsForOllamaEvenWhenToggleEnabled() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "ollama", "http://localhost:11434/v1", "qwen2.5:3b", "", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolProvider.complete(anyString(), anyList())).thenReturn("RAG answer");

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"));

        assertThat(response.answer()).isEqualTo("RAG answer");
        verify(toolCallingService, never()).chat(org.mockito.ArgumentMatchers.any(ToolCallingChatProvider.class), anyString(), anyList());
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(toolProvider).complete(promptCaptor.capture(), anyList());
        assertThat(promptCaptor.getValue()).doesNotContain("Quy tắc gọi công cụ");
    }

    @Test
    void respectsToolCallingToggleOffForExternalProvider() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, false)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolProvider.complete(anyString(), anyList())).thenReturn("RAG answer");

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"));

        assertThat(response.answer()).isEqualTo("RAG answer");
        verify(toolCallingService, never()).chat(
                org.mockito.ArgumentMatchers.any(ToolCallingChatProvider.class), anyString(), anyList());
        verify(toolProvider).complete(anyString(), anyList());
    }

    @Test
    void fallsBackToRagWhenToolCallingFails() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolCallingService.chat(org.mockito.ArgumentMatchers.any(ToolCallingChatProvider.class), anyString(), anyList()))
                .thenThrow(new RuntimeException("tools unsupported"));
        when(toolProvider.complete(anyString(), anyList())).thenReturn("RAG fallback");

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi"));

        assertThat(response.answer()).isEqualTo("RAG fallback");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.degraded()).isFalse();
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(toolProvider).complete(promptCaptor.capture(), anyList());
        assertThat(promptCaptor.getValue()).doesNotContain("Quy tắc gọi công cụ");
    }

    @Test
    void clearsCitationsWhenJobToolReturnsNoResults() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolCallingService.chat(org.mockito.ArgumentMatchers.eq(toolProvider), anyString(), anyList()))
                .thenReturn(new ChatToolCallingService.ToolChatResult(
                        "Không tìm thấy job phù hợp", List.of(), true));

        ChatResponse response = service.chat(new ChatRequest("Tìm job không tồn tại", "vi"));

        assertThat(response.answer()).isEqualTo("Không tìm thấy job phù hợp");
        assertThat(response.citations()).isEmpty();
    }

    @Test
    void sanitizesToolAnswerWithToolJobsAsFallbackSummary() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolCallingService.chat(org.mockito.ArgumentMatchers.eq(toolProvider), anyString(), anyList()))
                .thenReturn(new ChatToolCallingService.ToolChatResult(
                        "id=8 | Second Job | company=Test Corp", List.of(job(8L)), true));

        ChatResponse response = service.chat(new ChatRequest("Tìm job mới", "vi"));

        assertThat(response.answer()).contains("Second Job").doesNotContain("id=", "company=");
        assertThat(response.citations().getFirst().id()).isEqualTo(8L);
    }

    @Test
    void persistsRagTurnTraceWithPromptAndMetadata() {
        UUID conversationId = UUID.randomUUID();
        ChatSession session = new ChatSession(conversationId, false, List.of());
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Câu trả lời RAG");

        ChatResponse response = service.chat(new ChatRequest("Tìm việc", "vi"), session);

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.conversationId()).isEqualTo(conversationId);
        assertThat(saved.locale()).isEqualTo("vi");
        assertThat(saved.userMessage()).isEqualTo("Tìm việc");
        assertThat(saved.assistantAnswer()).isEqualTo("Câu trả lời RAG");
        assertThat(saved.citations()).hasSize(1);
        ChatHistoryService.TurnMetadata meta = saved.metadata();
        assertThat(meta.provider()).isEqualTo("ollama");
        assertThat(meta.model()).isEqualTo("qwen2.5:3b");
        assertThat(meta.promptProfile()).isEqualTo("LOCAL");
        assertThat(meta.mode()).isEqualTo("RAG");
        assertThat(meta.degraded()).isFalse();
        assertThat(meta.latencyMs()).isGreaterThanOrEqualTo(0);
        assertThat(meta.systemPrompt()).contains("FAQ knowledge", "Test Job");
        assertThat(meta.toolTrace()).isEmpty();
        assertThat(meta.requestMeta()).containsEntry("tool_used", false);
        assertThat(response.conversationId()).isEqualTo(conversationId.toString());
    }

    @Test
    void persistsPlanFiltersInRequestMeta() {
        UUID conversationId = UUID.randomUUID();
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of(), "parttime", null, null, null, null,
                null, "salary_desc", List.of(), true);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.SEARCH, criteria, 5, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.SALARY_DESC, false, false, null, null,
                List.of(), "parttime", null, null, null);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.SEARCH, List.of(job()), 1, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);
        when(provider.complete(anyString(), anyList())).thenReturn("Có job part-time");

        service.chat(new ChatRequest("việc bán thời gian nào có lương cao nhất", "vi"),
                new ChatSession(conversationId, false, List.of()));

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        Map<String, Object> requestMeta = captor.getValue().metadata().requestMeta();
        @SuppressWarnings("unchecked")
        Map<String, Object> planMeta = (Map<String, Object>) requestMeta.get("plan");
        assertThat(planMeta)
                .containsEntry("kind", "SEARCH")
                .containsEntry("job_type", "parttime")
                .containsEntry("sort", "SALARY_DESC")
                .containsEntry("limit", 5)
                .containsEntry("salary_required", true);
    }

    @Test
    void persistsDeterministicCountTraceWithoutPrompt() {
        UUID conversationId = UUID.randomUUID();
        ChatSession session = new ChatSession(conversationId, false, List.of());
        JobSearchCriteria criteria = new JobSearchCriteria(
                null, null, List.of("java"), "fulltime", new BigDecimal("1500"), null,
                null, null, "technova", "salary_desc", List.of(), true);
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.COUNT, criteria, 5, ChatQueryPlan.GroupBy.OVERVIEW,
                ChatQueryPlan.SortMode.SALARY_DESC, false, false, "TechNova", null,
                List.of("Java"), "fulltime", null, new BigDecimal("1500"), null);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.COUNT, List.of(job()), 7, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        service.chat(new ChatRequest("Có bao nhiêu job Java?", "vi"), session);

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.metadata().mode()).isEqualTo("COUNT");
        assertThat(saved.metadata().systemPrompt()).isNull();
        assertThat(saved.citations()).hasSize(1);
        assertThat(saved.metadata().requestMeta()).containsEntry("deterministic", true);
        verify(provider, never()).complete(anyString(), anyList());
    }

    @Test
    void persistsToolTraceAndToolMode() {
        ToolCallingChatProvider toolProvider = mock(ToolCallingChatProvider.class);
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(toolCallingService.chat(org.mockito.ArgumentMatchers.eq(toolProvider), anyString(), anyList()))
                .thenReturn(new ChatToolCallingService.ToolChatResult(
                        "Có job phù hợp", List.of(job(8L)), true, true,
                        List.of(new ToolTraceEntry("call_1", "search_jobs", "{\"query\":\"Java\"}",
                                "{\"total\":1}"))));

        UUID conversationId = UUID.randomUUID();
        service.chat(new ChatRequest("Tìm job mới", "vi"),
                new ChatSession(conversationId, false, List.of()));

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.metadata().mode()).isEqualTo("TOOL");
        assertThat(saved.metadata().systemPrompt()).contains("Quy tắc gọi công cụ");
        assertThat(saved.metadata().toolTrace()).hasSize(1);
        assertThat(saved.metadata().toolTrace().getFirst().name()).isEqualTo("search_jobs");
        assertThat(saved.metadata().requestMeta()).containsEntry("tool_used", true);
    }

    @Test
    void persistsDegradedFallbackTrace() {
        UUID conversationId = UUID.randomUUID();
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenThrow(new ChatProviderException("timeout"));

        ChatResponse response = service.chat(new ChatRequest("hello", "en"),
                new ChatSession(conversationId, false, List.of()));

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.metadata().degraded()).isTrue();
        assertThat(saved.metadata().mode()).isEqualTo("RAG");
        assertThat(saved.metadata().systemPrompt()).contains("FAQ knowledge");
        assertThat(saved.metadata().requestMeta()).containsEntry("provider_error", true);
        assertThat(response.degraded()).isTrue();
    }

    @Test
    void doesNotFailChatWhenHistoryPersistenceFails() {
        UUID conversationId = UUID.randomUUID();
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");
        org.mockito.Mockito.doThrow(new RuntimeException("db down"))
                .when(historyService).saveTurn(org.mockito.ArgumentMatchers.any(SaveTurnRequest.class));

        ChatResponse response = service.chat(new ChatRequest("Tìm việc", "vi"),
                new ChatSession(conversationId, false, List.of()));

        assertThat(response.answer()).isEqualTo("answer");
        assertThat(response.degraded()).isFalse();
        assertThat(response.citations()).hasSize(1);
    }

    @Test
    void returnsDegradedFallbackWithCitationsWhenProviderFails() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenThrow(new ChatProviderException("timeout"));

        ChatResponse response = service.chat(new ChatRequest("hello", "en"));

        assertThat(response.degraded()).isTrue();
        assertThat(response.answer()).contains("temporarily unavailable");
        assertThat(response.citations()).hasSize(1);
    }

    @Test
    void sanitizesRawJobContextDumpIntoNaturalSummary() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "Tại Remote Job Platform, job phù hợp là:\n"
                        + "1. id=7 | Test Job | company=Test Corp | category=Backend | type=fulltime "
                        + "| location=Remote | timezone=UTC+7 | salary=1000.00-2000.00 USD "
                        + "| tags=Java | url=/jobs/test-job-7");

        ChatResponse response = service.chat(new ChatRequest("job nào phù hợp?", "vi"));

        assertThat(response.answer())
                .doesNotContain("id=", "company=", "category=", "tags=", "|", "/jobs/")
                .contains("Test Job", "Test Corp", "1000 - 2000 USD");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void sanitizesRawContextDumpInEnglish() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "id=7 | Test Job | company=Test Corp | salary=1000.00-2000.00 USD");

        ChatResponse response = service.chat(new ChatRequest("Find a job", "en"));

        assertThat(response.answer())
                .doesNotContain("id=", "company=", "|")
                .contains("Test Job at Test Corp", "1000 - 2000 USD", "source links");
    }

    @Test
    void sanitizesFieldLabelDumpInEnglish() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "Company: Test Corp\nSalary: 1000 - 2000 USD\nLocation: Remote\nType: Full-time");

        ChatResponse response = service.chat(new ChatRequest("Find a job", "en"));

        assertThat(response.answer())
                .doesNotContain("Company:", "Salary:", "Location:", "Type:")
                .contains("Test Job at Test Corp", "1000 - 2000 USD");
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void sanitizesBulletFieldLabelDump() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "1. **Test Job**\n   - Công ty: Test Corp\n   - Lương: 1000 - 2000 USD\n   - Địa điểm: Remote");

        ChatResponse response = service.chat(new ChatRequest("So sánh job Frontend ở Hà Nội", "vi"));

        assertThat(response.answer())
                .doesNotContain("Công ty:", "Lương:", "Địa điểm:")
                .contains("Test Job", "Test Corp", "1000 - 2000 USD");
    }

    @Test
    void fallbackSummaryUsesEmploymentTypeInsteadOfRemoteLocation() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "id=7 | Test Job | company=Test Corp");

        ChatResponse vi = service.chat(new ChatRequest("Tìm việc", "vi"));
        assertThat(vi.answer())
                .contains("hình thức Full-time", "1000 - 2000 USD")
                .doesNotContain("địa điểm Remote", "Remote");

        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "id=7 | Test Job | company=Test Corp");
        ChatResponse en = service.chat(new ChatRequest("Find a job", "en"));
        assertThat(en.answer())
                .contains("type: Full-time", "1000 - 2000 USD")
                .doesNotContain("location: Remote", "Remote");
    }

    @Test
    void keepsNaturalAnswerTrimmed() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("  Hiện có vị trí Test Job tại Test Corp, lương 1000 - 2000 USD.  ");

        ChatResponse response = service.chat(new ChatRequest("Tìm việc", "vi"));

        assertThat(response.answer()).isEqualTo("Hiện có vị trí Test Job tại Test Corp, lương 1000 - 2000 USD.");
    }

    @Test
    void handlesRetrievalFailureWithoutCrashing() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenThrow(new RuntimeException("db down"));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        ChatResponse response = service.chat(new ChatRequest("hello", "en"));

        assertThat(response.degraded()).isFalse();
        assertThat(response.citations()).isEmpty();
    }

    private RetrievalOutcome searchOutcome(JobContext... jobs) {
        return RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(5), List.of(jobs));
    }

    private RetrievalOutcome searchOutcome(List<JobContext> jobs) {
        return RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(5), jobs);
    }

    private JobContext job() {
        return job(7L);
    }

    private JobContext job(long id) {
        return new JobContext(
                id,
                id == 7L ? "Test Job" : "Second Job",
                id == 7L ? "test-job" : "second-job",
                "Test Corp",
                "Backend",
                "fulltime",
                "Remote",
                "UTC+7",
                new BigDecimal("1000"),
                new BigDecimal("2000"),
                "USD",
                List.of("Java"),
                "Description",
                "Requirements",
                null,
                "/jobs/" + (id == 7L ? "test-job-7" : "second-job-8")
        );
    }
}
