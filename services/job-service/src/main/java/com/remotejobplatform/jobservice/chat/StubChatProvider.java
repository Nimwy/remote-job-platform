package com.remotejobplatform.jobservice.chat;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.chat.enabled", havingValue = "false", matchIfMissing = true)
public class StubChatProvider implements ChatProvider {

    @Override
    public String complete(String systemPrompt, List<Message> history) {
        String last = history.isEmpty() ? "" : history.getLast().content();
        return "Chatbot chưa được cấu hình (CHAT_ENABLED=false). "
                + "Bạn có thể bật Ollama hoặc dùng tìm kiếm việc làm. Câu hỏi: " + last;
    }
}
