package com.remotejobplatform.jobservice.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.ChatProvider.Message;
import com.remotejobplatform.jobservice.chat.ChatToolExecutor.ToolExecution;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolCall;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolMessage;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolSpec;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolTurn;

/**
 * Vòng lặp tool calling cho model ngoài: tối đa {@code toolMaxRounds} vòng thực thi tool
 * (mặc định 2) + 1 lần gọi cuối không gửi tools để buộc model trả lời.
 */
@Service
public class ChatToolCallingService {

    private static final Logger log = LoggerFactory.getLogger(ChatToolCallingService.class);
    private static final int MAX_TOOL_CALLS_PER_ROUND = 4;
    private static final int MAX_TOOL_CALLS_TOTAL = 8;
    private static final int MAX_ROUNDS_LIMIT = 3;
    private static final Set<String> JOB_TOOLS = Set.of(
            "search_jobs", "get_job_detail", "count_jobs", "stats");

    private final ChatToolExecutor toolExecutor;
    private final ChatProperties properties;

    public ChatToolCallingService(ChatToolExecutor toolExecutor, ChatProperties properties) {
        this.toolExecutor = toolExecutor;
        this.properties = properties;
    }

    public ToolChatResult chat(ToolCallingChatProvider provider,
                               String systemPrompt,
                               List<Message> history) {
        int maxRounds = Math.max(1, Math.min(properties.getToolMaxRounds(), MAX_ROUNDS_LIMIT));
        int maxJobs = Math.max(1, Math.min(properties.getMaxJobs(), 10));
        List<ToolMessage> messages = new ArrayList<>();
        for (Message message : history) {
            messages.add(ToolMessage.of(message.role(), message.content()));
        }
        List<ToolSpec> tools = toolExecutor.specs();
        List<JobContext> collectedJobs = new ArrayList<>();
        List<ToolTraceEntry> toolTrace = new ArrayList<>();
        boolean jobToolCalled = false;
        boolean toolUsed = false;
        int totalCalls = 0;

        for (int round = 0; round <= maxRounds; round++) {
            boolean allowTools = round < maxRounds;
            ToolTurn turn = provider.completeWithTools(
                    systemPrompt,
                    List.copyOf(messages),
                    allowTools ? tools : List.of());
            if (turn == null) {
                throw new ChatProviderException("LLM không trả về nội dung");
            }
            List<ToolCall> calls = turn.toolCalls();
            if (allowTools && !calls.isEmpty()) {
                toolUsed = true;
                List<ToolCall> limited = calls.stream().limit(MAX_TOOL_CALLS_PER_ROUND).toList();
                messages.add(ToolMessage.assistantToolCalls(turn.content(), limited));
                for (ToolCall call : limited) {
                    ToolExecution execution;
                    if (totalCalls >= MAX_TOOL_CALLS_TOTAL) {
                        execution = new ToolExecution(
                                call.name(), "{\"error\":\"tool_call_limit\"}", List.of());
                    } else {
                        totalCalls++;
                        try {
                            execution = toolExecutor.execute(call.name(), call.arguments(), maxJobs);
                        } catch (RuntimeException ex) {
                            log.warn("Tool {} execution failed: {}", call.name(), ex.getMessage());
                            execution = new ToolExecution(
                                    call.name(), "{\"error\":\"tool_execution_failed\"}", List.of());
                        }
                    }
                    if (JOB_TOOLS.contains(call.name())) {
                        jobToolCalled = true;
                    }
                    if (execution.jobs() != null) {
                        collectedJobs.addAll(execution.jobs());
                    }
                    toolTrace.add(new ToolTraceEntry(
                            call.id(),
                            call.name(),
                            truncate(call.arguments(), 2000),
                            truncate(execution.contentJson(), 8000)));
                    messages.add(ToolMessage.toolResult(
                            call.id(), call.name(), execution.contentJson()));
                }
                continue;
            }
            if (turn.content() != null && !turn.content().isBlank()) {
                return new ToolChatResult(
                        turn.content().trim(), List.copyOf(collectedJobs), jobToolCalled,
                        toolUsed, List.copyOf(toolTrace));
            }
            if (!calls.isEmpty()) {
                throw new ChatProviderException("Tool loop kết thúc mà không có câu trả lời cuối");
            }
            throw new ChatProviderException("LLM trả về câu trả lời rỗng");
        }
        throw new ChatProviderException("Tool loop vượt quá số vòng cho phép");
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }

    public record ToolTraceEntry(
            String id,
            String name,
            String arguments,
            String result
    ) {
    }

    public record ToolChatResult(
            String answer,
            List<JobContext> jobs,
            boolean jobToolCalled,
            boolean toolUsed,
            List<ToolTraceEntry> toolTrace
    ) {
        public ToolChatResult {
            jobs = jobs == null ? List.of() : List.copyOf(jobs);
            toolTrace = toolTrace == null ? List.of() : List.copyOf(toolTrace);
        }

        public ToolChatResult(String answer, List<JobContext> jobs, boolean jobToolCalled) {
            this(answer, jobs, jobToolCalled, jobToolCalled, List.of());
        }
    }
}
