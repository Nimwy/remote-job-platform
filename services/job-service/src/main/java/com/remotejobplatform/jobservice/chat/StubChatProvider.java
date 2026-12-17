package com.remotejobplatform.jobservice.chat;

import java.util.List;

public class StubChatProvider implements ChatProvider {

    @Override
    public String complete(String systemPrompt, List<Message> history) {
        String last = history.isEmpty() ? "" : history.getLast().content();
        return "Chatbot chưa được cấu hình. Bạn có thể bật provider AI hoặc dùng tìm kiếm việc làm. "
                + "Câu hỏi: " + last;
    }
}
