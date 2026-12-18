package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.remotejobplatform.jobservice.chat.ChatHistoryService;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.ChatSession;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.SaveTurnRequest;
import com.remotejobplatform.jobservice.chat.ChatHistoryService.TurnMetadata;
import com.remotejobplatform.jobservice.chat.ChatToolCallingService.ToolTraceEntry;
import com.remotejobplatform.jobservice.chat.dto.Citation;

import jakarta.servlet.http.Cookie;

class AdminChatHistoryApiIntegrationTest extends AbstractIntegrationTest {

    private static final long ADMIN_ID = 9000L;
    private static final long HR_ID = 4001L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ChatHistoryService historyService;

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
    void requiresAdminRole() throws Exception {
        UUID conversationId = createConversation(
                "vi", "openai", "gpt-4o-mini", "EXTERNAL",
                "Tìm Java", "Có Java", "RAG", false, List.of(), List.of(), Map.of());

        mockMvc.perform(get("/api/admin/chat-conversations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .cookie(new Cookie("access_token", accessToken(HR_ID, "HR"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.forbidden_admin"));
        mockMvc.perform(get("/api/admin/chat-conversations/{id}", conversationId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/admin/chat-conversations/{id}", conversationId))
                .andExpect(status().isUnauthorized());
        assertThat(conversationCount()).isEqualTo(1);
    }

    @Test
    void listsConversationsWithFiltersAndPagination() throws Exception {
        UUID rag = createConversation(
                "vi", "openai", "gpt-4o-mini", "EXTERNAL",
                "Tìm Java", "Có Java", "RAG", false,
                List.of(new Citation(1L, "Java Developer", "/jobs/java-developer-1")),
                List.of(), Map.of("tool_used", false));
        UUID count = createConversation(
                "vi", "ollama", "qwen2.5:3b", "LOCAL",
                "Có bao nhiêu job?", "Hiện có 2 tin", "COUNT", false,
                List.of(), List.of(), Map.of("deterministic", true));
        UUID degraded = createConversation(
                "en", "openai", "gpt-4o-mini", "EXTERNAL",
                "Find Python", "Fallback answer", "RAG", true,
                List.of(), List.of(), Map.of("provider_error", true));
        UUID tool = createConversation(
                "vi", "openai", "gpt-4o-mini", "EXTERNAL",
                "Find DevOps with tool", "Tool answer", "TOOL", false,
                List.of(),
                List.of(new ToolTraceEntry("call_1", "search_jobs", "{}", "{\"total\":1}")),
                Map.of("tool_used", true));

        mockMvc.perform(get("/api/admin/chat-conversations").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(20));

        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("page", "2").param("page_size", "2")
                        .cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andExpect(jsonPath("$.items.length()").value(2));

        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("q", "Java").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(rag.toString()))
                .andExpect(jsonPath("$.items[0].provider").value("openai"))
                .andExpect(jsonPath("$.items[0].model").value("gpt-4o-mini"))
                .andExpect(jsonPath("$.items[0].prompt_profile").value("EXTERNAL"))
                .andExpect(jsonPath("$.items[0].message_count").value(2))
                .andExpect(jsonPath("$.items[0].last_mode").value("RAG"))
                .andExpect(jsonPath("$.items[0].last_degraded").value(false))
                .andExpect(jsonPath("$.items[0].has_degraded").value(false))
                .andExpect(jsonPath("$.items[0].has_tools").value(false))
                .andExpect(jsonPath("$.items[0].first_message").value("Tìm Java"))
                .andExpect(jsonPath("$.items[0].last_message").value("Có Java"));

        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("q", "Python").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(degraded.toString()))
                .andExpect(jsonPath("$.items[0].last_degraded").value(true))
                .andExpect(jsonPath("$.items[0].has_degraded").value(true));

        assertListIds("provider", "openai", rag, degraded, tool);
        assertListIds("provider", "ollama", count);
        assertListIds("model", "gpt-4o-mini", rag, degraded, tool);
        assertListIds("prompt_profile", "external", rag, degraded, tool);
        assertListIds("prompt_profile", "LOCAL", count);
        assertListIds("mode", "TOOL", tool);
        assertListIds("mode", "COUNT", count);
        assertListIds("mode", "FOLLOW_UP");
        assertListIds("degraded", "true", degraded);
        assertListIds("degraded", "false", rag, count, tool);
        assertListIds("has_tools", "true", tool);
        assertListIds("has_tools", "false", rag, count, degraded);

        UUID older = createConversation(
                "vi", "ollama", "qwen2.5:3b", "LOCAL",
                "Old question", "Old answer", "RAG", false,
                List.of(), List.of(), Map.of());
        jdbcTemplate.update(
                "UPDATE chat_conversations SET updated_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2025-01-15T00:00:00Z")), older);

        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("from", "2025-06-01T00:00:00Z").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("to", "2025-02-01T00:00:00Z").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(older.toString()));

        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("prompt_profile", "local").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void detailReturnsMessagesSystemPromptToolTraceAndCitations() throws Exception {
        ChatSession session = historyService.resolveSession(null);
        UUID conversationId = session.conversationId();
        historyService.saveTurn(new SaveTurnRequest(
                conversationId, "vi", "Tìm Java", "Có Java",
                List.of(new Citation(1L, "Java Developer", "/jobs/java-developer-1")),
                new TurnMetadata(
                        "openai", "gpt-4o-mini", "EXTERNAL", "TOOL", false, 88,
                        "SYSTEM PROMPT FULL",
                        List.of(new ToolTraceEntry(
                                "call_1", "search_jobs",
                                "{\"query\":\"Java\"}", "{\"total\":1}")),
                        Map.of("tool_used", true, "history_messages", 0))));
        historyService.saveTurn(new SaveTurnRequest(
                conversationId, "vi", "job đó yêu cầu gì?", "Yêu cầu Java",
                List.of(new Citation(1L, "Java Developer", "/jobs/java-developer-1")),
                new TurnMetadata(
                        "openai", "gpt-4o-mini", "EXTERNAL", "FOLLOW_UP", false, 50,
                        "FOLLOWUP PROMPT", List.of(), Map.of("follow_up", true))));

        mockMvc.perform(get("/api/admin/chat-conversations/{id}", conversationId)
                        .cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(conversationId.toString()))
                .andExpect(jsonPath("$.message_count").value(4))
                .andExpect(jsonPath("$.has_tools").value(true))
                .andExpect(jsonPath("$.has_degraded").value(false))
                .andExpect(jsonPath("$.last_mode").value("FOLLOW_UP"))
                .andExpect(jsonPath("$.provider").value("openai"))
                .andExpect(jsonPath("$.messages.length()").value(4))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value("Tìm Java"))
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].mode").value("TOOL"))
                .andExpect(jsonPath("$.messages[1].provider").value("openai"))
                .andExpect(jsonPath("$.messages[1].prompt_profile").value("EXTERNAL"))
                .andExpect(jsonPath("$.messages[1].latency_ms").value(88))
                .andExpect(jsonPath("$.messages[1].degraded").value(false))
                .andExpect(jsonPath("$.messages[1].system_prompt").value("SYSTEM PROMPT FULL"))
                .andExpect(jsonPath("$.messages[1].tool_trace[0].name").value("search_jobs"))
                .andExpect(jsonPath("$.messages[1].tool_trace[0].arguments").value("{\"query\":\"Java\"}"))
                .andExpect(jsonPath("$.messages[1].request_meta.tool_used").value(true))
                .andExpect(jsonPath("$.messages[1].citations[0].url")
                        .value("/jobs/java-developer-1"))
                .andExpect(jsonPath("$.messages[3].mode").value("FOLLOW_UP"))
                .andExpect(jsonPath("$.messages[3].system_prompt").value("FOLLOWUP PROMPT"));

        mockMvc.perform(get("/api/admin/chat-conversations/{id}", UUID.randomUUID())
                        .cookie(adminCookie()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("chat.conversation_not_found"));
    }

    @Test
    void deletesConversationAndMessages() throws Exception {
        UUID firstId = createConversation(
                "vi", "openai", "gpt-4o-mini", "EXTERNAL",
                "Tìm Java", "Có Java", "RAG", false, List.of(), List.of(), Map.of());
        UUID secondId = createConversation(
                "vi", "ollama", "qwen2.5:3b", "LOCAL",
                "Tìm React", "Có React", "RAG", false, List.of(), List.of(), Map.of());

        mockMvc.perform(delete("/api/admin/chat-conversations/{id}", firstId)
                        .cookie(adminCookie()))
                .andExpect(status().isOk());

        assertThat(conversationExists(firstId)).isFalse();
        assertThat(messageCount(firstId)).isZero();
        assertThat(conversationExists(secondId)).isTrue();
        assertThat(messageCount(secondId)).isEqualTo(2);

        mockMvc.perform(get("/api/admin/chat-conversations/{id}", firstId)
                        .cookie(adminCookie()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/admin/chat-conversations/{id}", firstId)
                        .cookie(adminCookie()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("chat.conversation_not_found"));
    }

    @Test
    void validatesFiltersAndPagination() throws Exception {
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("page", "0").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("page_size", "101").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("provider", "nope").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("prompt_profile", "BAD").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("mode", "BAD").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("from", "not-a-date").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
        mockMvc.perform(get("/api/admin/chat-conversations")
                        .param("from", "2026-12-18T00:00:00Z")
                        .param("to", "2026-12-17T00:00:00Z")
                        .cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private void assertListIds(String param, String value, UUID... expected) throws Exception {
        var requestBuilder = get("/api/admin/chat-conversations")
                .param(param, value)
                .cookie(adminCookie());
        var result = mockMvc.perform(requestBuilder)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(expected.length))
                .andReturn();
        if (expected.length > 0) {
            String body = result.getResponse().getContentAsString();
            for (UUID id : expected) {
                assertThat(body).contains(id.toString());
            }
        }
    }

    private UUID createConversation(String locale,
                                    String provider,
                                    String model,
                                    String promptProfile,
                                    String userMessage,
                                    String assistantAnswer,
                                    String mode,
                                    boolean degraded,
                                    List<Citation> citations,
                                    List<ToolTraceEntry> toolTrace,
                                    Map<String, Object> requestMeta) {
        ChatSession session = historyService.resolveSession(null);
        UUID conversationId = session.conversationId();
        historyService.saveTurn(new SaveTurnRequest(
                conversationId,
                locale,
                userMessage,
                assistantAnswer,
                citations,
                new TurnMetadata(
                        provider, model, promptProfile, mode, degraded, 55,
                        "system prompt snapshot", toolTrace, requestMeta)));
        return conversationId;
    }

    private Cookie adminCookie() {
        return new Cookie("access_token", accessToken(ADMIN_ID, "ADMIN"));
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
    }

    private int conversationCount() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_conversations", Integer.class);
        return count == null ? 0 : count;
    }

    private boolean conversationExists(UUID conversationId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_conversations WHERE id = ?",
                Integer.class, conversationId);
        return count != null && count > 0;
    }

    private int messageCount(UUID conversationId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_messages WHERE conversation_id = ?",
                Integer.class, conversationId);
        return count == null ? 0 : count;
    }
}
