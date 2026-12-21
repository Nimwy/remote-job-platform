package com.remotejobplatform.jobservice.chat;

import java.util.List;

/** Provider hỗ trợ stream câu trả lời qua SSE OpenAI-compatible (`stream: true`). */
public interface StreamingChatProvider extends ChatProvider {

    String streamComplete(String systemPrompt, List<Message> history, StreamCallbacks callbacks);

    interface StreamCallbacks {
        void onDelta(String text);

        boolean isCancelled();
    }
}
