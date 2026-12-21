package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.remotejobplatform.jobservice.chat.ChatProperties;

import jakarta.servlet.http.Cookie;

class ChatControllerStreamIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatProperties chatProperties;

    private Long javaJobId;

    @BeforeEach
    void setUp() {
        chatProperties.setMaxConversationMessages(100);
        jdbcTemplate.update("DELETE FROM chat_settings");
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
        javaJobId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'java-developer'", Long.class);
    }

    @AfterEach
    void tearDown() {
        chatProperties.setMaxConversationMessages(100);
        jdbcTemplate.update("DELETE FROM chat_settings");
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
    }

    @Test
    void streamsDeterministicAnswerWithCookieAndPersistsTurn() throws Exception {
        MvcResult started = mockMvc.perform(post("/api/chat/stream")
                        .header("X-Forwarded-For", "10.0.8.1")
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Có bao nhiêu job Java?","locale":"vi"}
                                """))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(5000);
        MvcResult completed = mockMvc.perform(asyncDispatch(started)).andReturn();

        assertThat(completed.getResponse().getStatus()).isEqualTo(200);
        assertThat(completed.getResponse().getContentType()).contains("text/event-stream");
        String cookie = completed.getResponse().getHeader("Set-Cookie");
        assertThat(cookie)
                .contains("rjp_chat_session=", "HttpOnly", "SameSite=Lax", "Path=/");
        String conversationId = cookieValue(cookie);
        assertThat(UUID.fromString(conversationId)).isNotNull();

        String body = completed.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:meta", "\"conversation_id\":\"" + conversationId + "\"")
                .contains("event:status", "\"stage\":\"retrieving\"", "\"stage\":\"deterministic\"")
                .contains("event:delta", "**1**")
                .contains("event:done", "\"mode\":\"COUNT\"", "\"degraded\":false");
        assertThat(body).doesNotContain("system_prompt", "tool_trace", "request_meta");

        Map<String, Object> conversation = jdbcTemplate.queryForMap(
                "SELECT * FROM chat_conversations WHERE id = ?", UUID.fromString(conversationId));
        assertThat(conversation.get("message_count")).isEqualTo(2);
        assertThat(conversation.get("last_mode")).isEqualTo("COUNT");
        Map<String, Object> assistant = jdbcTemplate.queryForMap(
                "SELECT * FROM chat_messages WHERE conversation_id = ? AND role = 'assistant'",
                UUID.fromString(conversationId));
        assertThat(assistant.get("mode")).isEqualTo("COUNT");
        assertThat(String.valueOf(assistant.get("request_meta")))
                .contains("deterministic", "\"streamed\": true");
        assertThat(String.valueOf(assistant.get("citations"))).contains("java-developer-" + javaJobId);

        mockMvc.perform(get("/api/chat/history")
                        .cookie(new Cookie("rjp_chat_session", conversationId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[1].content").value(org.hamcrest.Matchers.containsString("**1**")));
    }

    @Test
    void streamsRagThroughNonStreamingFallbackProviderAndPersists() throws Exception {
        MvcResult started = mockMvc.perform(post("/api/chat/stream")
                        .header("X-Forwarded-For", "10.0.8.2")
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm job Java","locale":"vi"}
                                """))
                .andExpect(request().asyncStarted())
                .andReturn();
        started.getAsyncResult(5000);
        MvcResult completed = mockMvc.perform(asyncDispatch(started)).andReturn();

        String body = completed.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:status", "\"stage\":\"thinking\"", "\"stage\":\"generating\"")
                .contains("event:delta", "Chatbot chưa được cấu hình")
                .contains("event:done", "\"mode\":\"RAG\"");
        Map<String, Object> assistant = jdbcTemplate.queryForMap("""
                SELECT * FROM chat_messages WHERE role = 'assistant' ORDER BY id DESC LIMIT 1
                """);
        assertThat(assistant.get("mode")).isEqualTo("RAG");
        assertThat(String.valueOf(assistant.get("request_meta"))).contains("\"streamed\": true");
    }

    @Test
    void validatesStreamRequestBeforeOpeningSse() throws Exception {
        mockMvc.perform(post("/api/chat/stream")
                        .header("X-Forwarded-For", "10.0.8.3")
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"\",\"locale\":\"vi\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private String cookieValue(String header) {
        assertThat(header).isNotNull();
        for (String part : header.split(";")) {
            String trimmed = part.trim();
            if (trimmed.startsWith("rjp_chat_session=")) {
                return trimmed.substring("rjp_chat_session=".length());
            }
        }
        throw new AssertionError("Missing rjp_chat_session cookie in " + header);
    }
}
