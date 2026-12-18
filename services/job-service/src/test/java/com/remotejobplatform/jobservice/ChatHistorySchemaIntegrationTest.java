package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.remotejobplatform.jobservice.entity.ChatConversationEntity;
import com.remotejobplatform.jobservice.entity.ChatMessageEntity;
import com.remotejobplatform.jobservice.repository.ChatConversationRepository;
import com.remotejobplatform.jobservice.repository.ChatMessageRepository;

class ChatHistorySchemaIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ChatConversationRepository conversationRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        clean();
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void persistsConversationAndMessagesWithJsonbMetadata() {
        UUID conversationId = UUID.randomUUID();
        ChatConversationEntity conversation = new ChatConversationEntity();
        conversation.setId(conversationId);
        conversation.setLocale("vi");
        conversation.setProvider("openai");
        conversation.setModel("gpt-4o-mini");
        conversation.setPromptProfile("EXTERNAL");
        conversation.setMessageCount(2);
        conversation.setLastMode("RAG");
        conversation.setLastDegraded(false);
        conversationRepository.saveAndFlush(conversation);

        ChatMessageEntity userMessage = new ChatMessageEntity();
        userMessage.setConversationId(conversationId);
        userMessage.setRole("user");
        userMessage.setContent("Tìm job Java");
        userMessage.setLocale("vi");
        messageRepository.saveAndFlush(userMessage);

        ChatMessageEntity assistantMessage = new ChatMessageEntity();
        assistantMessage.setConversationId(conversationId);
        assistantMessage.setRole("assistant");
        assistantMessage.setContent("Có một job Java phù hợp.");
        assistantMessage.setCitations("[{\"id\":51,\"title\":\"Java Developer\",\"url\":\"/jobs/java-developer-51\"}]");
        assistantMessage.setProvider("openai");
        assistantMessage.setModel("gpt-4o-mini");
        assistantMessage.setPromptProfile("EXTERNAL");
        assistantMessage.setLocale("vi");
        assistantMessage.setMode("RAG");
        assistantMessage.setDegraded(false);
        assistantMessage.setLatencyMs(120);
        assistantMessage.setSystemPrompt("system prompt snapshot");
        assistantMessage.setToolTrace("[{\"name\":\"search_jobs\",\"arguments\":{\"query\":\"Java\"}}]");
        assistantMessage.setRequestMeta("{\"tool_calling\":false}");
        messageRepository.saveAndFlush(assistantMessage);

        List<ChatMessageEntity> messages =
                messageRepository.findByConversationIdOrderByIdAsc(conversationId);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).getRole()).isEqualTo("user");
        assertThat(messages.get(0).getContent()).isEqualTo("Tìm job Java");
        assertThat(messages.get(1).getRole()).isEqualTo("assistant");
        assertThat(messages.get(1).getLatencyMs()).isEqualTo(120);
        assertThat(messages.get(1).getSystemPrompt()).isEqualTo("system prompt snapshot");
        assertThat(messages.get(1).getCitations()).contains("Java Developer");
        assertThat(messages.get(1).getToolTrace()).contains("search_jobs");
        assertThat(messages.get(1).getRequestMeta()).contains("tool_calling");
        assertThat(messageRepository.countByConversationId(conversationId)).isEqualTo(2);

        ChatConversationEntity loaded = conversationRepository.findById(conversationId).orElseThrow();
        assertThat(loaded.getMessageCount()).isEqualTo(2);
        assertThat(loaded.getLastMode()).isEqualTo("RAG");
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();

        conversationRepository.deleteById(conversationId);
        conversationRepository.flush();
        assertThat(conversationRepository.findById(conversationId)).isEmpty();
        assertThat(messageRepository.findByConversationIdOrderByIdAsc(conversationId)).isEmpty();
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
    }
}
