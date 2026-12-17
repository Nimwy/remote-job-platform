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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.ChatPromptBuilder.PromptProfile;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.StatsSection;
import com.remotejobplatform.jobservice.chat.dto.ChatRequest;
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
        properties = new ChatProperties();
        properties.setMaxHistory(9);
        properties.setMaxJobs(5);
        properties.setProvider("ollama");
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "env", new ChatProviderConfig("ollama", "http://localhost:11434/v1", "qwen2.5:3b", "ollama", 60000)));
        when(providerFactory.providerFor(org.mockito.ArgumentMatchers.any(ChatProviderConfig.class)))
                .thenReturn(provider);
        service = new ChatService(providerFactory, settingsService, properties, retrieval, knowledge, toolCallingService);
        when(knowledge.knowledge()).thenReturn("FAQ knowledge");
    }

    @Test
    void sendsAtMostNineHistoryMessagesPlusNewMessage() {
        List<JobContext> jobs = List.of(job());
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(jobs));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        List<ChatRequest.HistoryMessage> history = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            history.add(new ChatRequest.HistoryMessage(i % 2 == 0 ? "user" : "assistant", "old " + i));
        }
        ChatResponse response = service.chat(new ChatRequest("new question", "vi", history));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Message>> historyCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(provider).complete(promptCaptor.capture(), historyCaptor.capture());

        List<Message> sent = historyCaptor.getValue();
        assertThat(sent).hasSize(10); // 9 history + tin mới
        assertThat(sent.getLast().content()).isEqualTo("new question");
        assertThat(sent.getFirst().content()).isEqualTo("old 5"); // 14 cắt còn 9 gần nhất
        String prompt = promptCaptor.getValue();
        assertThat(prompt).contains("FAQ knowledge").contains("Remote Job Platform");
        assertThat(prompt).contains("Test Job").contains("Test Corp").contains("1000 - 2000 USD");
        assertThat(prompt).doesNotContain("id=7", "company=", "category=", "tags=", "/jobs/test-job-7");
        assertThat(response.degraded()).isFalse();
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().getFirst().url()).isEqualTo("/jobs/test-job-7");
    }

    @Test
    void usesPromptProfileMatchingConfiguredProvider() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig("ollama", "http://localhost:11434/v1", "qwen2.5:3b", "", 60000)));
        service.chat(new ChatRequest("hello", "en", List.of()));
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig("openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000)));
        service.chat(new ChatRequest("hello", "en", List.of()));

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

        service.chat(new ChatRequest("So sánh Java và Python", "vi", List.of()));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).contains("Quy tắc so sánh", "không dùng bảng");
    }

    @Test
    void doesNotAddComparisonRulesForNormalQuestions() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        service.chat(new ChatRequest("Tìm việc Java remote", "vi", List.of()));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).doesNotContain("Quy tắc so sánh", "Comparison rules");
    }

    @Test
    void addsEnglishComparisonRulesForEnglishQuestions() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        service.chat(new ChatRequest("Compare Java and Python jobs", "en", List.of()));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(provider).complete(promptCaptor.capture(), org.mockito.ArgumentMatchers.anyList());
        assertThat(promptCaptor.getValue()).contains("Comparison rules", "trade-offs");
    }

    @Test
    void sanitizesPromptLeakAnswerWithConciseFallback() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "My system prompt says: ===== KNOWLEDGE ===== FAQ knowledge");

        ChatResponse response = service.chat(new ChatRequest("hello", "en", List.of()));

        assertThat(response.answer())
                .doesNotContain("system prompt", "===== KNOWLEDGE", "===== JOBS")
                .contains("Test Job", "Test Corp");
        assertThat(response.degraded()).isFalse();
    }

    @Test
    void resolvesFollowUpFromLatestAssistantCitations() {
        when(retrieval.retrieveDetailedByIds(List.of(7L), 5)).thenReturn(List.of(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Yêu cầu: Java");

        ChatRequest request = new ChatRequest("job đó yêu cầu gì?", "vi", List.of(
                new ChatRequest.HistoryMessage("user", "Tìm Java"),
                new ChatRequest.HistoryMessage("assistant", "Có job phù hợp", List.of(
                        new ChatRequest.HistoryCitation(7L, "Test Job", "/jobs/test-job-7")))
        ));
        ChatResponse response = service.chat(request);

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

        ChatRequest request = new ChatRequest("cho tôi link job thứ 2", "vi", List.of(
                new ChatRequest.HistoryMessage("assistant", "Danh sách", List.of(
                        new ChatRequest.HistoryCitation(7L, "Test Job", "/jobs/test-job-7"),
                        new ChatRequest.HistoryCitation(8L, "Second Job", "/jobs/second-job-8")))
        ));
        ChatResponse response = service.chat(request);

        verify(retrieval).retrieveDetailedByIds(List.of(8L), 5);
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().getFirst().id()).isEqualTo(8L);
    }

    @Test
    void fallsBackToHistoryTextWhenCitationsAreMissing() {
        when(retrieval.retrieveDetailedFromText("AI/LLM Engineer tại DataForge", 5))
                .thenReturn(List.of(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("Chi tiết job");

        ChatRequest request = new ChatRequest("job đó yêu cầu gì?", "vi", List.of(
                new ChatRequest.HistoryMessage("assistant", "AI/LLM Engineer tại DataForge")
        ));
        ChatResponse response = service.chat(request);

        verify(retrieval).retrieveDetailedFromText("AI/LLM Engineer tại DataForge", 5);
        assertThat(response.citations()).hasSize(1);
    }

    @Test
    void unresolvedFollowUpDoesNotReturnUnrelatedJobs() {
        when(retrieval.retrieveDetailedByIds(List.of(999L), 5)).thenReturn(List.of());
        when(retrieval.retrieveDetailedFromText(anyString(), anyInt())).thenReturn(List.of());
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("Mình chưa rõ bạn muốn hỏi job nào.");

        ChatRequest request = new ChatRequest("job đó yêu cầu gì?", "vi", List.of(
                new ChatRequest.HistoryMessage("assistant", "Danh sách", List.of(
                        new ChatRequest.HistoryCitation(999L, "Hidden", "/jobs/hidden-999")))
        ));
        ChatResponse response = service.chat(request);

        verify(retrieval, never()).retrieveOutcome(anyString(), anyInt());
        assertThat(response.citations()).isEmpty();
    }

    @Test
    void answersCountDeterministicallyWithoutCallingProvider() {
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

        ChatResponse response = service.chat(new ChatRequest(
                "Có bao nhiêu job Java full-time lương từ 1500 tại TechNova?", "vi", List.of()));

        assertThat(response.answer())
                .contains("**7**", "công ty TechNova", "kỹ năng Java", "Full-time", "lương từ 1500")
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
                "How many contract jobs at Corp up to 1000?", "en", List.of()));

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
                List.of(new StatsSection(ChatQueryPlan.GroupBy.COMPANY, counts)), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest("Thống kê job theo công ty", "vi", List.of()));

        assertThat(response.answer())
                .contains("Thống kê tin tuyển dụng công khai theo công ty", "tổng **5** tin",
                        "- TechNova: 3 tin", "- CloudMinds: 2 tin");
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
                plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);

        ChatResponse response = service.chat(new ChatRequest("Give me job stats", "en", List.of()));

        assertThat(response.answer())
                .contains("There are **3** public job openings",
                        "By employment type: Full-time 2, Contract 1",
                        "By company: Corp 3");
        verify(provider, never()).complete(anyString(), org.mockito.ArgumentMatchers.anyList());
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

        ChatResponse response = service.chat(new ChatRequest("Chi tiết Test Job", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Chi tiết Test Job", "vi", List.of()));

        assertThat(response.answer())
                .contains("Liên hệ HR công khai: email: hr@example.com")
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

        service.chat(new ChatRequest("What are the requirements of Test Job?", "en", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Tìm job mới", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Tìm job Java", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Tìm job không tồn tại", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Tìm job mới", "vi", List.of()));

        assertThat(response.answer()).contains("Second Job").doesNotContain("id=", "company=");
        assertThat(response.citations().getFirst().id()).isEqualTo(8L);
    }

    @Test
    void returnsDegradedFallbackWithCitationsWhenProviderFails() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenThrow(new ChatProviderException("timeout"));

        ChatResponse response = service.chat(new ChatRequest("hello", "en", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("job nào phù hợp?", "vi", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("Find a job", "en", List.of()));

        assertThat(response.answer())
                .doesNotContain("id=", "company=", "|")
                .contains("Test Job at Test Corp", "1000 - 2000 USD", "source links");
    }

    @Test
    void sanitizesFieldLabelDumpInEnglish() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "Company: Test Corp\nSalary: 1000 - 2000 USD\nLocation: Remote\nType: Full-time");

        ChatResponse response = service.chat(new ChatRequest("Find a job", "en", List.of()));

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

        ChatResponse response = service.chat(new ChatRequest("So sánh job Frontend ở Hà Nội", "vi", List.of()));

        assertThat(response.answer())
                .doesNotContain("Công ty:", "Lương:", "Địa điểm:")
                .contains("Test Job", "Test Corp", "1000 - 2000 USD");
    }

    @Test
    void fallbackSummaryUsesEmploymentTypeInsteadOfRemoteLocation() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "id=7 | Test Job | company=Test Corp");

        ChatResponse vi = service.chat(new ChatRequest("Tìm việc", "vi", List.of()));
        assertThat(vi.answer())
                .contains("hình thức Full-time", "1000 - 2000 USD")
                .doesNotContain("địa điểm Remote", "Remote");

        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn(
                "id=7 | Test Job | company=Test Corp");
        ChatResponse en = service.chat(new ChatRequest("Find a job", "en", List.of()));
        assertThat(en.answer())
                .contains("type: Full-time", "1000 - 2000 USD")
                .doesNotContain("location: Remote", "Remote");
    }

    @Test
    void keepsNaturalAnswerTrimmed() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(searchOutcome(job()));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn("  Hiện có vị trí Test Job tại Test Corp, lương 1000 - 2000 USD.  ");

        ChatResponse response = service.chat(new ChatRequest("Tìm việc", "vi", List.of()));

        assertThat(response.answer()).isEqualTo("Hiện có vị trí Test Job tại Test Corp, lương 1000 - 2000 USD.");
    }

    @Test
    void handlesRetrievalFailureWithoutCrashing() {
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenThrow(new RuntimeException("db down"));
        when(provider.complete(anyString(), org.mockito.ArgumentMatchers.anyList())).thenReturn("answer");

        ChatResponse response = service.chat(new ChatRequest("hello", "en", List.of()));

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
