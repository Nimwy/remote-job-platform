package com.remotejobplatform.jobservice.chat;

import com.remotejobplatform.jobservice.chat.dto.ChatResponse;

/** Sink nhận sự kiện SSE trong lúc ChatService xử lý một lượt chat. */
public interface ChatStreamSink {

    void meta(String conversationId);

    void status(String stage);

    void delta(String text);

    void replace(String answer, String reason);

    void done(ChatResponse response, String mode);

    void error(String code, String message, boolean retryable);

    boolean isCancelled();
}
