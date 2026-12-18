package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.ChatToolExecutor.ToolExecution;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolCall;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolMessage;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolSpec;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolTurn;

class ChatToolCallingServiceTest {

    private ChatToolExecutor executor;
    private ToolCallingChatProvider provider;
    private ChatProperties properties;
    private ChatToolCallingService service;

    @BeforeEach
    void setUp() {
        executor = mock(ChatToolExecutor.class);
        provider = mock(ToolCallingChatProvider.class);
        properties = new ChatProperties();
        properties.setMaxJobs(5);
        properties.setToolMaxRounds(2);
        service = new ChatToolCallingService(executor, properties);
        when(executor.specs()).thenReturn(List.of(
                new ToolSpec("search_jobs", "Search public jobs", Map.of("type", "object"))));
    }

    @Test
    void executesToolCallThenReturnsFinalAnswer() {
        when(provider.completeWithTools(anyString(), anyList(), anyList()))
                .thenReturn(
                        new ToolTurn(null, List.of(
                                new ToolCall("call_1", "search_jobs", "{\"query\":\"Java\"}"))),
                        new ToolTurn("Có job phù hợp", List.of()));
        when(executor.execute(eq("search_jobs"), eq("{\"query\":\"Java\"}"), eq(5)))
                .thenReturn(new ToolExecution("search_jobs", "{\"total\":1}", List.of(job(7L))));

        ChatToolCallingService.ToolChatResult result = service.chat(
                provider, "system prompt", List.of(new Message("user", "Tìm job Java")));

        assertThat(result.answer()).isEqualTo("Có job phù hợp");
        assertThat(result.jobs()).extracting(JobContext::id).containsExactly(7L);
        assertThat(result.jobToolCalled()).isTrue();
        assertThat(result.toolUsed()).isTrue();
        assertThat(result.toolTrace()).hasSize(1);
        assertThat(result.toolTrace().getFirst().name()).isEqualTo("search_jobs");
        assertThat(result.toolTrace().getFirst().arguments()).isEqualTo("{\"query\":\"Java\"}");
        assertThat(result.toolTrace().getFirst().result()).isEqualTo("{\"total\":1}");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ToolMessage>> messagesCaptor = ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ToolSpec>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(provider, times(2)).completeWithTools(
                eq("system prompt"), messagesCaptor.capture(), toolsCaptor.capture());

        assertThat(toolsCaptor.getAllValues().get(0)).hasSize(1);
        assertThat(toolsCaptor.getAllValues().get(1)).hasSize(1);

        List<ToolMessage> secondMessages = messagesCaptor.getAllValues().get(1);
        assertThat(secondMessages).hasSize(3);
        assertThat(secondMessages.get(0).role()).isEqualTo("user");
        ToolMessage assistant = secondMessages.get(1);
        assertThat(assistant.role()).isEqualTo("assistant");
        assertThat(assistant.content()).isEmpty();
        assertThat(assistant.toolCalls()).hasSize(1);
        assertThat(assistant.toolCalls().getFirst().id()).isEqualTo("call_1");
        assertThat(assistant.toolCalls().getFirst().name()).isEqualTo("search_jobs");
        ToolMessage tool = secondMessages.get(2);
        assertThat(tool.role()).isEqualTo("tool");
        assertThat(tool.toolCallId()).isEqualTo("call_1");
        assertThat(tool.name()).isEqualTo("search_jobs");
        assertThat(tool.content()).isEqualTo("{\"total\":1}");
    }

    @Test
    void executesMultipleRoundsAndOmitsToolsOnFinalCall() {
        when(provider.completeWithTools(anyString(), anyList(), anyList()))
                .thenReturn(
                        new ToolTurn(null, List.of(new ToolCall("call_1", "search_jobs", "{}"))),
                        new ToolTurn(null, List.of(new ToolCall("call_2", "search_jobs", "{}"))),
                        new ToolTurn("Kết quả cuối", List.of()));
        when(executor.execute(eq("search_jobs"), anyString(), anyInt()))
                .thenReturn(
                        new ToolExecution("search_jobs", "{\"total\":1}", List.of(job(7L))),
                        new ToolExecution("search_jobs", "{\"total\":1}", List.of(job(8L))));

        ChatToolCallingService.ToolChatResult result = service.chat(
                provider, "sys", List.of(new Message("user", "Tìm 2 job")));

        assertThat(result.answer()).isEqualTo("Kết quả cuối");
        assertThat(result.jobs()).extracting(JobContext::id).containsExactly(7L, 8L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ToolSpec>> toolsCaptor = ArgumentCaptor.forClass(List.class);
        verify(provider, times(3)).completeWithTools(anyString(), anyList(), toolsCaptor.capture());
        assertThat(toolsCaptor.getAllValues().get(0)).hasSize(1);
        assertThat(toolsCaptor.getAllValues().get(1)).hasSize(1);
        assertThat(toolsCaptor.getAllValues().get(2)).isEmpty();
        verify(executor, times(2)).execute(eq("search_jobs"), anyString(), anyInt());
    }

    @Test
    void throwsWhenFinalRoundOnlyHasToolCalls() {
        properties.setToolMaxRounds(1);
        when(provider.completeWithTools(anyString(), anyList(), anyList()))
                .thenReturn(
                        new ToolTurn(null, List.of(new ToolCall("call_1", "search_jobs", "{}"))),
                        new ToolTurn(null, List.of(new ToolCall("call_2", "search_jobs", "{}"))));
        when(executor.execute(eq("search_jobs"), anyString(), anyInt()))
                .thenReturn(new ToolExecution("search_jobs", "{\"total\":0}", List.of()));

        assertThatThrownBy(() -> service.chat(
                provider, "sys", List.of(new Message("user", "Tìm job"))))
                .isInstanceOf(ChatProviderException.class);
        verify(executor, times(1)).execute(eq("search_jobs"), anyString(), anyInt());
    }

    @Test
    void returnsToolExecutionErrorToModelAndContinues() {
        properties.setToolMaxRounds(1);
        when(provider.completeWithTools(anyString(), anyList(), anyList()))
                .thenReturn(
                        new ToolTurn(null, List.of(new ToolCall("call_1", "search_jobs", "{}"))),
                        new ToolTurn("Không thể lấy dữ liệu lúc này", List.of()));
        when(executor.execute(eq("search_jobs"), anyString(), anyInt()))
                .thenThrow(new RuntimeException("db down"));

        ChatToolCallingService.ToolChatResult result = service.chat(
                provider, "sys", List.of(new Message("user", "Tìm job")));

        assertThat(result.answer()).isEqualTo("Không thể lấy dữ liệu lúc này");
        assertThat(result.jobToolCalled()).isTrue();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ToolMessage>> messagesCaptor = ArgumentCaptor.forClass(List.class);
        verify(provider, times(2)).completeWithTools(anyString(), messagesCaptor.capture(), anyList());
        ToolMessage toolMessage = messagesCaptor.getAllValues().get(1).getLast();
        assertThat(toolMessage.role()).isEqualTo("tool");
        assertThat(toolMessage.content()).contains("tool_execution_failed");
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
                "/jobs/test-job-" + id
        );
    }
}
