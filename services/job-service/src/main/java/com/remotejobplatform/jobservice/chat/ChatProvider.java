package com.remotejobplatform.jobservice.chat;

import java.util.List;

public interface ChatProvider {

    String complete(String systemPrompt, List<Message> history);

    record Message(String role, String content) {
    }

    class ChatProviderException extends RuntimeException {
        public ChatProviderException(String message) {
            super(message);
        }

        public ChatProviderException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
