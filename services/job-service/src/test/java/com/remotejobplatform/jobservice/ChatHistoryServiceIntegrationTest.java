package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.remotejobplatform.jobservice.chat.ChatHistoryService;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.ChatSession;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.SaveTurnRequest;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.TurnMetadata;
import com.remotejobplatform.jobservice.chat.ChatProperties;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolTraceEntry;
import com.remotejobplatform.jobservice.chat.dto.ChatHistoryResponse;
import com.remotejobplatform.jobservice.chat.dto.Citation;
import com.remotejobplatform.jobservice.entity.ChatConversationEntity;
import com.remotejobplatform.jobservice.entity.ChatMessageEntity;
import com.remotejobplatform.jobservice.repository.ChatConversationRepository;
import com.remotejobplatform.jobservice.repository.ChatMessageRepository;

class ChatHistoryServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ChatHistoryService historyService;

    @Autowired
    private ChatConversationRepository conversationRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatProperties properties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        properties.setMaxConversationMessages(100);
        properties.setMaxHistory(9);
        clean();
    }

    @AfterEach
    void tearDown() {
        properties.setMaxConversationMessages(100);
        properties.setMaxHistory(9);
        clean();
    }

    @Test
    void resolveSessionAndSaveTurnPersistHistoryAndTrace() {
        ChatSession newSession = historyService.resolveSession(null);
        assertThat(newSession.newConversation()).isTrue();
        assertThat(newSession.conversationId()).isNotNull();
        assertThat(newSession.history()).isEmpty();

        UUID conversationId = newSession.conversationId();
        historyService.saveTurn(new SaveTurnRequest(
                conversationId,
                "vi",
                "Tìm Java",
                "Có một job Java phù hợp.",
                List.of(new Citation(7L, "Java Developer", "/jobs/java-developer-7")),
                new TurnMetadata(
                        "ollama",
                        "qwen2.5:3b",
                        "LOCAL",
                        "RAG",
                        false,
                        120,
                        "system prompt snapshot",
                        List.of(new ToolTraceEntry("call_1", "search_jobs", "{}", "{\"total\":1}")),
                        Map.of("tool_used", false, "history_messages", 0))));

        ChatConversationEntity conversation =
                conversationRepository.findById(conversationId).orElseThrow();
        assertThat(conversation.getMessageCount()).isEqualTo(2);
        assertThat(conversation.getLocale()).isEqualTo("vi");
        assertThat(conversation.getProvider()).isEqualTo("ollama");
        assertThat(conversation.getModel()).isEqualTo("qwen2.5:3b");
        assertThat(conversation.getPromptProfile()).isEqualTo("LOCAL");
        assertThat(conversation.getLastMode()).isEqualTo("RAG");
        assertThat(conversation.isLastDegraded()).isFalse();
        assertThat(conversation.getClosedAt()).isNull();

        List<ChatMessageEntity> messages =
                messageRepository.findByConversationIdOrderByIdAsc(conversationId);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).getRole()).isEqualTo("user");
        assertThat(messages.get(0).getContent()).isEqualTo("Tìm Java");
        assertThat(messages.get(0).getProvider()).isNull();
        assertThat(messages.get(1).getRole()).isEqualTo("assistant");
        assertThat(messages.get(1).getContent()).isEqualTo("Có một job Java phù hợp.");
        assertThat(messages.get(1).getCitations()).contains("Java Developer");
        assertThat(messages.get(1).getMode()).isEqualTo("RAG");
        assertThat(messages.get(1).getLatencyMs()).isEqualTo(120);
        assertThat(messages.get(1).getSystemPrompt()).isEqualTo("system prompt snapshot");
        assertThat(messages.get(1).getToolTrace()).contains("search_jobs");
        assertThat(messages.get(1).getRequestMeta()).contains("tool_used");

        ChatSession resumed = historyService.resolveSession(conversationId);
        assertThat(resumed.newConversation()).isFalse();
        assertThat(resumed.conversationId()).isEqualTo(conversationId);
        assertThat(resumed.history()).hasSize(2);
        assertThat(resumed.history().get(1).citations()).hasSize(1);
        assertThat(resumed.history().get(1).citations().getFirst().id()).isEqualTo(7L);

        ChatHistoryResponse publicHistory = historyService.loadHistory(conversationId);
        assertThat(publicHistory.messages()).hasSize(2);
        assertThat(publicHistory.messages().get(0).role()).isEqualTo("user");
        assertThat(publicHistory.messages().get(1).citations().getFirst().url())
                .isEqualTo("/jobs/java-developer-7");
        assertThat(publicHistory.messages().get(1).createdAt()).isNotNull();
        assertThat(historyService.loadHistory(null).messages()).isEmpty();
        assertThat(historyService.loadHistory(UUID.randomUUID()).messages()).isEmpty();
    }

    @Test
    void rotatesConversationWhenMaxMessagesReached() {
        properties.setMaxConversationMessages(4);
        ChatSession first = historyService.resolveSession(null);
        UUID firstId = first.conversationId();

        saveSimpleTurn(firstId, "u1", "a1");
        saveSimpleTurn(firstId, "u2", "a2");

        ChatConversationEntity closed = conversationRepository.findById(firstId).orElseThrow();
        assertThat(closed.getMessageCount()).isEqualTo(4);
        assertThat(closed.getClosedAt()).isNotNull();

        ChatSession next = historyService.resolveSession(firstId);
        assertThat(next.newConversation()).isTrue();
        assertThat(next.conversationId()).isNotEqualTo(firstId);
        assertThat(next.history()).isEmpty();

        saveSimpleTurn(next.conversationId(), "u3", "a3");
        assertThat(messageRepository.findByConversationIdOrderByIdAsc(firstId)).hasSize(4);
        assertThat(messageRepository.findByConversationIdOrderByIdAsc(next.conversationId())).hasSize(2);
        assertThat(historyService.loadHistory(firstId).messages()).hasSize(4);
    }

    @Test
    void clampsConversationMessageLimitAtHardCap100() {
        properties.setMaxConversationMessages(500);

        UUID nearFull = UUID.randomUUID();
        ChatConversationEntity ninetyNine = new ChatConversationEntity();
        ninetyNine.setId(nearFull);
        ninetyNine.setLocale("vi");
        ninetyNine.setMessageCount(99);
        ninetyNine.setLastDegraded(false);
        conversationRepository.saveAndFlush(ninetyNine);

        ChatSession rotated = historyService.resolveSession(nearFull);
        assertThat(rotated.newConversation()).isTrue();
        assertThat(rotated.conversationId()).isNotEqualTo(nearFull);

        UUID fullAt98 = UUID.randomUUID();
        ChatConversationEntity ninetyEight = new ChatConversationEntity();
        ninetyEight.setId(fullAt98);
        ninetyEight.setLocale("vi");
        ninetyEight.setMessageCount(98);
        ninetyEight.setLastDegraded(false);
        conversationRepository.saveAndFlush(ninetyEight);

        ChatSession resumed = historyService.resolveSession(fullAt98);
        assertThat(resumed.newConversation()).isFalse();
        assertThat(resumed.conversationId()).isEqualTo(fullAt98);
    }

    @Test
    void sessionHistoryOnlyContainsLastMaxHistoryMessages() {
        properties.setMaxHistory(2);
        ChatSession first = historyService.resolveSession(null);
        UUID conversationId = first.conversationId();
        saveSimpleTurn(conversationId, "u1", "a1");
        saveSimpleTurn(conversationId, "u2", "a2");

        ChatSession resumed = historyService.resolveSession(conversationId);
        assertThat(resumed.history()).hasSize(2);
        assertThat(resumed.history().get(0).content()).isEqualTo("u2");
        assertThat(resumed.history().get(1).content()).isEqualTo("a2");
    }

    private void saveSimpleTurn(UUID conversationId, String userMessage, String assistantAnswer) {
        historyService.saveTurn(new SaveTurnRequest(
                conversationId,
                "vi",
                userMessage,
                assistantAnswer,
                List.of(),
                new TurnMetadata(
                        "ollama", "qwen2.5:3b", "LOCAL", "RAG", false, 10,
                        "prompt", List.of(), Map.of("test", true))));
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
    }
}
