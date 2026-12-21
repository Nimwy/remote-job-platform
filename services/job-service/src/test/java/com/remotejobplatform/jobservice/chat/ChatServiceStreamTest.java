package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.remotejobplatform.jobservice.chat.ChatHistoryService.ChatSession;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.SaveTurnRequest;
import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolMessage;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolSpec;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolTurn;
import com.remotejobplatform.jobservice.chat.dto.ChatRequest;
import com.remotejobplatform.jobservice.chat.dto.ChatResponse;

class ChatServiceStreamTest {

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
        providerFactory = mock(ChatProviderFactory.class);
        settingsService = mock(ChatSettingsService.class);
        retrieval = mock(JobRetrievalService.class);
        knowledge = mock(KnowledgeService.class);
        toolCallingService = mock(ChatToolCallingService.class);
        historyService = mock(ChatHistoryService.class);
        properties = new ChatProperties();
        properties.setMaxHistory(9);
        properties.setMaxJobs(10);
        properties.setProvider("ollama");
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "env", new ChatProviderConfig(
                        "ollama", "http://localhost:11434/v1", "qwen2.5:3b", "", 60000)));
        when(knowledge.knowledge()).thenReturn("FAQ knowledge");
        service = new ChatService(providerFactory, settingsService, properties, retrieval, knowledge,
                toolCallingService, historyService);
    }

    @Test
    void streamsDeterministicAnswerWithoutCallingProviderAndPersistsOnce() {
        ChatQueryPlan plan = new ChatQueryPlan(
                ChatQueryPlan.Kind.COUNT, ChatQueryPlanner.emptyCriteria(), 5,
                ChatQueryPlan.GroupBy.OVERVIEW, ChatQueryPlan.SortMode.NEWEST,
                false, false, null, null, List.of(), null, null, null, null);
        RetrievalOutcome outcome = new RetrievalOutcome(
                RetrievalOutcome.Kind.COUNT, List.of(job()), 1, List.of(), plan);
        when(retrieval.retrieveOutcome(anyString(), anyInt())).thenReturn(outcome);
        ChatProvider provider = mock(ChatProvider.class);
        when(providerFactory.providerFor(any())).thenReturn(provider);

        RecordingSink sink = new RecordingSink();
        UUID conversationId = UUID.randomUUID();
        service.streamChat(new ChatRequest("Có bao nhiêu job Java?", "vi"),
                new ChatSession(conversationId, false, List.of()), sink);

        assertThat(sink.events).containsExactly(
                "meta", "status:retrieving", "status:deterministic", "delta", "done:COUNT");
        assertThat(sink.texts).singleElement().asString().contains("**1**");
        assertThat(sink.doneMode).isEqualTo("COUNT");
        assertThat(sink.doneResponse.conversationId()).isEqualTo(conversationId.toString());
        verify(provider, never()).complete(anyString(), anyList());

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService, times(1)).saveTurn(captor.capture());
        assertThat(captor.getValue().metadata().requestMeta()).containsEntry("streamed", true);
    }

    @Test
    void streamsRagDeltaChunksAndPersistsFinalAnswer() {
        StreamingStubProvider provider = new StreamingStubProvider(
                List.of("Xin ", "chào", "!"), null);
        when(providerFactory.providerFor(any())).thenReturn(provider);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job())));

        RecordingSink sink = new RecordingSink();
        UUID conversationId = UUID.randomUUID();
        service.streamChat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(conversationId, false, List.of()), sink);

        assertThat(sink.texts).containsExactly("Xin ", "chào", "!");
        assertThat(sink.events).contains("status:thinking");
        assertThat(sink.doneResponse.answer()).isEqualTo("Xin chào!");
        assertThat(sink.doneMode).isEqualTo("RAG");
        assertThat(sink.events).noneMatch(event -> event.startsWith("replace:"));
        assertThat(sink.doneResponse.degraded()).isFalse();

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.assistantAnswer()).isEqualTo("Xin chào!");
        assertThat(saved.metadata().requestMeta()).containsEntry("streamed", true);
    }

    @Test
    void streamsRawDeltasThenReplacesWithSafeFallbackOnGuardrail() {
        StreamingStubProvider provider = new StreamingStubProvider(
                List.of("Công ty: Test Corp\n", "Lương: 1000 - 2000 USD"), null);
        when(providerFactory.providerFor(any())).thenReturn(provider);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job())));

        RecordingSink sink = new RecordingSink();
        service.streamChat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(UUID.randomUUID(), false, List.of()), sink);

        assertThat(sink.texts).containsExactly("Công ty: Test Corp\n", "Lương: 1000 - 2000 USD");
        assertThat(sink.events).contains("replace:raw_dump", "done:RAG");
        assertThat(sink.replacement).contains("Test Job").doesNotContain("Công ty:", "Lương:");
        assertThat(sink.doneResponse.answer()).isEqualTo(sink.replacement);

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.assistantAnswer()).isEqualTo(sink.replacement);
        assertThat(saved.metadata().requestMeta())
                .containsEntry("streamed", true)
                .containsEntry("guardrail_fallback", "raw_dump");
    }

    @Test
    void streamProviderFailureAfterPartialDeltaReplacesWithDegradedFallback() {
        StreamingStubProvider provider = new StreamingStubProvider(
                List.of("partial"), new ChatProviderException("timeout"));
        when(providerFactory.providerFor(any())).thenReturn(provider);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job())));

        RecordingSink sink = new RecordingSink();
        service.streamChat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(UUID.randomUUID(), false, List.of()), sink);

        assertThat(sink.texts).containsExactly("partial");
        assertThat(sink.events).contains("replace:provider_error", "done:RAG");
        assertThat(sink.replacement).contains("tạm thời chưa phản hồi");
        assertThat(sink.doneResponse.degraded()).isTrue();

        ArgumentCaptor<SaveTurnRequest> captor = ArgumentCaptor.forClass(SaveTurnRequest.class);
        verify(historyService).saveTurn(captor.capture());
        SaveTurnRequest saved = captor.getValue();
        assertThat(saved.assistantAnswer()).isEqualTo(sink.replacement);
        assertThat(saved.metadata().degraded()).isTrue();
        assertThat(saved.metadata().requestMeta())
                .containsEntry("provider_error", true)
                .containsEntry("streamed", true);
    }

    @Test
    void streamProviderFailureBeforeDeltaEmitsDegradedFallback() {
        StreamingStubProvider provider = new StreamingStubProvider(
                List.of(), new ChatProviderException("timeout"));
        when(providerFactory.providerFor(any())).thenReturn(provider);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job())));

        RecordingSink sink = new RecordingSink();
        service.streamChat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(UUID.randomUUID(), false, List.of()), sink);

        assertThat(sink.events).contains("status:generating", "delta", "done:RAG");
        assertThat(sink.texts).singleElement().asString().contains("tạm thời chưa phản hồi");
        assertThat(sink.events).noneMatch(event -> event.startsWith("replace:"));
        assertThat(sink.doneResponse.degraded()).isTrue();
        verify(historyService).saveTurn(any(SaveTurnRequest.class));
    }

    @Test
    void doesNotPersistPartialTurnWhenClientCancelsStream() {
        StreamingStubProvider provider = new StreamingStubProvider(List.of("one", "two"), null);
        when(providerFactory.providerFor(any())).thenReturn(provider);
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job())));

        RecordingSink sink = new RecordingSink();
        sink.cancelOnDelta = true;
        service.streamChat(new ChatRequest("Tìm job Java", "vi"),
                new ChatSession(UUID.randomUUID(), false, List.of()), sink);

        assertThat(sink.doneResponse).isNull();
        assertThat(sink.events).noneMatch(event -> event.startsWith("done:"));
        verify(historyService, never()).saveTurn(any(SaveTurnRequest.class));
    }

    @Test
    void toolCallingPathEmitsToolStatusThenFinalAnswer() {
        ToolStubProvider toolProvider = new ToolStubProvider();
        when(providerFactory.providerFor(any())).thenReturn(toolProvider);
        when(settingsService.resolve()).thenReturn(new ChatSettingsService.ResolvedChatSettings(
                "db", new ChatProviderConfig(
                        "openai", "https://api.openai.com/v1", "gpt-4o-mini", "sk-test", 60000, true)));
        when(retrieval.retrieveOutcome(anyString(), anyInt()))
                .thenReturn(RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job())));
        when(toolCallingService.chat(any(ToolCallingChatProvider.class), anyString(), anyList()))
                .thenReturn(new ChatToolCallingService.ToolChatResult(
                        "Có job phù hợp", List.of(job(8L)), true, true, List.of()));

        RecordingSink sink = new RecordingSink();
        service.streamChat(new ChatRequest("Tìm job mới", "vi"),
                new ChatSession(UUID.randomUUID(), false, List.of()), sink);

        assertThat(sink.events).contains("status:tools", "status:generating", "delta", "done:TOOL");
        assertThat(sink.texts).containsExactly("Có job phù hợp");
        assertThat(sink.doneResponse.citations()).hasSize(2);
        verify(historyService).saveTurn(any(SaveTurnRequest.class));
    }

    private RetrievalOutcome searchOutcome(JobContext job) {
        return RetrievalOutcome.search(ChatQueryPlanner.emptyPlan(10), List.of(job));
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

    private static final class StreamingStubProvider implements StreamingChatProvider {
        private final List<String> chunks;
        private final RuntimeException failure;

        private StreamingStubProvider(List<String> chunks, RuntimeException failure) {
            this.chunks = chunks;
            this.failure = failure;
        }

        @Override
        public String complete(String systemPrompt, List<Message> history) {
            throw new AssertionError("streamComplete should be used");
        }

        @Override
        public String streamComplete(String systemPrompt,
                                     List<Message> history,
                                     StreamCallbacks callbacks) {
            if (chunks.isEmpty() && failure != null) {
                throw failure;
            }
            StringBuilder result = new StringBuilder();
            for (String chunk : chunks) {
                callbacks.onDelta(chunk);
                result.append(chunk);
            }
            if (failure != null) {
                throw failure;
            }
            return result.toString();
        }
    }

    private static final class ToolStubProvider implements ToolCallingChatProvider {
        @Override
        public String complete(String systemPrompt, List<Message> history) {
            throw new AssertionError("tool path should be used");
        }

        @Override
        public ToolTurn completeWithTools(String systemPrompt,
                                          List<ToolMessage> messages,
                                          List<ToolSpec> tools) {
            throw new AssertionError("tool service should be mocked");
        }
    }

    private static final class RecordingSink implements ChatStreamSink {
        private final List<String> events = new ArrayList<>();
        private final List<String> texts = new ArrayList<>();
        private ChatResponse doneResponse;
        private String doneMode;
        private String replacement;
        private boolean cancelled;
        private boolean cancelOnDelta;

        @Override
        public void meta(String conversationId) {
            events.add("meta");
        }

        @Override
        public void status(String stage) {
            events.add("status:" + stage);
        }

        @Override
        public void delta(String text) {
            events.add("delta");
            texts.add(text);
            if (cancelOnDelta) {
                cancelled = true;
            }
        }

        @Override
        public void replace(String answer, String reason) {
            events.add("replace:" + reason);
            replacement = answer;
        }

        @Override
        public void done(ChatResponse response, String mode) {
            events.add("done:" + mode);
            doneResponse = response;
            doneMode = mode;
        }

        @Override
        public void error(String code, String message, boolean retryable) {
            events.add("error:" + code);
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }
}
