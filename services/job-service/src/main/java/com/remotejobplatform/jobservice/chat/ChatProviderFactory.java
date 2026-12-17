package com.remotejobplatform.jobservice.chat;

import org.springframework.stereotype.Component;

@Component
public class ChatProviderFactory {

    /** Provider theo cấu hình hiện tại; config null nghĩa là chatbot chưa được bật. */
    public ChatProvider providerFor(ChatProviderConfig config) {
        if (config == null) {
            return new StubChatProvider();
        }
        return new OpenAiCompatibleChatProvider(config);
    }

    /** Tạo provider mới cho cấu hình ứng viên (dùng khi test kết nối trước khi lưu). */
    public OpenAiCompatibleChatProvider create(ChatProviderConfig config) {
        return new OpenAiCompatibleChatProvider(config);
    }
}
