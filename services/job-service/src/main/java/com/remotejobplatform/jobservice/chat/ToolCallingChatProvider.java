package com.remotejobplatform.jobservice.chat;

import java.util.List;
import java.util.Map;

/**
 * Provider hỗ trợ giao thức tool calling kiểu OpenAI-compatible.
 * Chỉ các model ngoài (OpenAI/DeepSeek/Gemini/custom) dùng interface này;
 * Ollama local tiếp tục dùng luồng RAG deterministic.
 */
public interface ToolCallingChatProvider extends ChatProvider {

    ToolTurn completeWithTools(String systemPrompt, List<ToolMessage> messages, List<ToolSpec> tools);

    record ToolMessage(
            String role,
            String content,
            List<ToolCall> toolCalls,
            String toolCallId,
            String name
    ) {
        public static ToolMessage of(String role, String content) {
            return new ToolMessage(role, content, null, null, null);
        }

        public static ToolMessage assistantToolCalls(String content, List<ToolCall> toolCalls) {
            return new ToolMessage("assistant", content == null ? "" : content, toolCalls, null, null);
        }

        public static ToolMessage toolResult(String toolCallId, String name, String content) {
            return new ToolMessage("tool", content, null, toolCallId, name);
        }
    }

    record ToolCall(String id, String name, String arguments) {
    }

    record ToolTurn(String content, List<ToolCall> toolCalls) {
        public ToolTurn {
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        }

        public boolean hasToolCalls() {
            return !toolCalls.isEmpty();
        }
    }

    record ToolSpec(String name, String description, Map<String, Object> parameters) {
    }
}
