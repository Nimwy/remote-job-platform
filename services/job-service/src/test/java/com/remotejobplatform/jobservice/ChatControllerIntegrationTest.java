package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ChatControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatProperties chatProperties;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private Long javaJobId;

    @BeforeEach
    void setUp() {
        chatProperties.setMaxConversationMessages(100);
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
        jdbcTemplate.update("DELETE FROM chat_messages");
        jdbcTemplate.update("DELETE FROM chat_conversations");
    }

    @Test
    void chatReturnsAnswerCitationsAndPersistsConversation() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm việc Java remote","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").isNotEmpty())
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.citations[0].url").value("/jobs/java-developer-" + javaJobId))
                .andReturn();

        String conversationId = conversationIdFrom(result);
        assertThat(conversationId).isNotBlank();
        assertThat(UUID.fromString(conversationId)).isNotNull();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie)
                .contains("rjp_chat_session=" + conversationId, "HttpOnly", "SameSite=Lax", "Path=/")
                .doesNotContain("Max-Age", "Expires");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("system_prompt", "tool_trace");

        Map<String, Object> conversation = jdbcTemplate.queryForMap(
                "SELECT * FROM chat_conversations WHERE id = ?", UUID.fromString(conversationId));
        assertThat(conversation.get("message_count")).isEqualTo(2);
        assertThat(conversation.get("locale")).isEqualTo("vi");
        assertThat(conversation.get("provider")).isEqualTo("stub");
        assertThat(conversation.get("last_mode")).isEqualTo("RAG");
        assertThat(conversation.get("last_degraded")).isEqualTo(false);

        Map<String, Object> assistant = jdbcTemplate.queryForMap(
                "SELECT * FROM chat_messages WHERE conversation_id = ? AND role = 'assistant'",
                UUID.fromString(conversationId));
        assertThat(assistant.get("mode")).isEqualTo("RAG");
        assertThat(assistant.get("degraded")).isEqualTo(false);
        assertThat(String.valueOf(assistant.get("system_prompt"))).contains("Remote Job Platform");
        assertThat(String.valueOf(assistant.get("request_meta"))).contains("tool_calling_enabled");
        assertThat(String.valueOf(assistant.get("citations"))).contains("java-developer-" + javaJobId);
    }

    @Test
    void historyEndpointLoadsMessagesFromDatabaseAndOmitsInternalMetadata() throws Exception {
        MvcResult first = mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm việc Java","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String conversationId = conversationIdFrom(first);

        mockMvc.perform(post("/api/chat")
                        .cookie(new Cookie("rjp_chat_session", conversationId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm việc React","locale":"vi"}
                                """))
                .andExpect(status().isOk());

        MvcResult history = mockMvc.perform(get("/api/chat/history")
                        .cookie(new Cookie("rjp_chat_session", conversationId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(4))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value("Tìm việc Java"))
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].citations[0].url")
                        .value("/jobs/java-developer-" + javaJobId))
                .andExpect(jsonPath("$.messages[2].content").value("Tìm việc React"))
                .andReturn();
        assertThat(history.getResponse().getContentAsString())
                .doesNotContain("system_prompt", "tool_trace", "request_meta", "\"provider\"", "\"mode\"");

        mockMvc.perform(get("/api/chat/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(0));
        mockMvc.perform(get("/api/chat/history")
                        .cookie(new Cookie("rjp_chat_session", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(0));
    }

    @Test
    void invalidLegacyCookieStartsNewConversation() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/chat")
                        .cookie(new Cookie("rjp_chat_session", "1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Xin chào","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        String conversationId = conversationIdFrom(result);
        assertThat(conversationId).isNotEqualTo("1");
        assertThat(UUID.fromString(conversationId)).isNotNull();
        Integer conversations = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_conversations WHERE id = ?",
                Integer.class, UUID.fromString(conversationId));
        assertThat(conversations).isEqualTo(1);
    }

    @Test
    void followUpUsesStoredCitationsFromDatabase() throws Exception {
        MvcResult first = mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm Java","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String conversationId = conversationIdFrom(first);

        mockMvc.perform(post("/api/chat")
                        .cookie(new Cookie("rjp_chat_session", conversationId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"job đó yêu cầu gì?","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.citations[0].url").value("/jobs/java-developer-" + javaJobId));

        Integer messageCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_messages WHERE conversation_id = ?",
                Integer.class, UUID.fromString(conversationId));
        assertThat(messageCount).isEqualTo(4);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"job đó yêu cầu gì?","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.citations.length()").value(0));
    }

    @Test
    void countAndStatsQuestionsReturnDeterministicAnswersAndArePersisted() throws Exception {
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Có bao nhiêu job Java?","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("**1**")))
                .andExpect(jsonPath("$.answer", containsString("kỹ năng Java")))
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.citations[0].url").value("/jobs/java-developer-" + javaJobId));
        Map<String, Object> countRow = latestAssistantMessage();
        assertThat(countRow.get("mode")).isEqualTo("COUNT");
        assertThat(countRow.get("system_prompt")).isNull();
        assertThat(String.valueOf(countRow.get("request_meta"))).contains("deterministic");

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Thống kê job theo công ty","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("Thống kê tin tuyển dụng công khai theo công ty")))
                .andExpect(jsonPath("$.answer", containsString("- Corp: 3 tin")))
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.citations.length()").value(0));
        Map<String, Object> statsRow = latestAssistantMessage();
        assertThat(statsRow.get("mode")).isEqualTo("STATS");
        assertThat(statsRow.get("system_prompt")).isNull();
        assertThat(String.valueOf(statsRow.get("request_meta"))).contains("deterministic");
    }

    @Test
    void rotatesConversationAndCookieWhenMessageLimitReached() throws Exception {
        chatProperties.setMaxConversationMessages(4);
        MvcResult first = mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm Java","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String firstId = conversationIdFrom(first);

        MvcResult second = mockMvc.perform(post("/api/chat")
                        .cookie(new Cookie("rjp_chat_session", firstId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm React","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(second.getResponse().getHeader("Set-Cookie")).isNull();

        MvcResult third = mockMvc.perform(post("/api/chat")
                        .cookie(new Cookie("rjp_chat_session", firstId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm DevOps","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String newId = conversationIdFrom(third);
        assertThat(newId).isNotEqualTo(firstId);
        assertThat(UUID.fromString(newId)).isNotNull();

        Integer oldMessages = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_messages WHERE conversation_id = ?",
                Integer.class, UUID.fromString(firstId));
        Integer newMessages = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_messages WHERE conversation_id = ?",
                Integer.class, UUID.fromString(newId));
        assertThat(oldMessages).isEqualTo(4);
        assertThat(newMessages).isEqualTo(2);
    }

    @Test
    void ignoresLegacyClientHistoryField() throws Exception {
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"Tìm Java","locale":"vi","history":[
                                  {"role":"user","content":"old"},
                                  {"role":"assistant","content":"old answer"}
                                ]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").isNotEmpty());
    }

    @Test
    void partTimeHighestSalaryQueryRetrievesPartTimeJobAndPersistsPlan() throws Exception {
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE slug = 'frontend'", Long.class);
        Long partTimeJobId = jdbcTemplate.queryForObject("""
                INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone,
                                  salary_min, salary_max, currency, description, requirements, status,
                                  views, expires_at, created_at, updated_at)
                VALUES (1001, ?, 'Junior React Developer', 'junior-react-parttime', 'parttime',
                        'Remote', 'UTC+7', 600, 1000, 'USD',
                        'Build React UI part-time', '1+ year React', 'approved',
                        0, NULL, now(), now())
                RETURNING id
                """, Long.class, categoryId);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"việc bán thời gian nào có lương cao nhất","locale":"vi"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.citations.length()").value(1))
                .andExpect(jsonPath("$.citations[0].url")
                        .value("/jobs/junior-react-parttime-" + partTimeJobId))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("Junior React Developer"),
                        org.hamcrest.Matchers.containsString("hình thức Part-time"),
                        org.hamcrest.Matchers.containsString("600 - 1000 USD"),
                        org.hamcrest.Matchers.containsString("lương cao nhất"))));

        Map<String, Object> assistant = latestAssistantMessage();
        assertThat(assistant.get("mode")).isEqualTo("RANKING");
        JsonNode requestMeta = jsonMapper.readTree(String.valueOf(assistant.get("request_meta")));
        JsonNode planMeta = requestMeta.get("plan");
        assertThat(planMeta.get("kind").asText()).isEqualTo("SEARCH");
        assertThat(planMeta.get("job_type").asText()).isEqualTo("parttime");
        assertThat(planMeta.get("sort").asText()).isEqualTo("SALARY_DESC");
        assertThat(planMeta.get("salary_required").asBoolean()).isTrue();
        assertThat(planMeta.get("limit").asInt()).isEqualTo(10);
        assertThat(requestMeta.get("list_answer").asBoolean()).isTrue();
        assertThat(String.valueOf(assistant.get("system_prompt")))
                .contains("Junior React Developer", "Part-time");
    }

    @Test
    void rejectsTooLongMessage() throws Exception {
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"" + "x".repeat(2001) + "\",\"locale\":\"vi\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private Map<String, Object> latestAssistantMessage() {
        return jdbcTemplate.queryForMap("""
                SELECT * FROM chat_messages
                 WHERE role = 'assistant'
                 ORDER BY id DESC
                 LIMIT 1
                """);
    }

    private String conversationIdFrom(MvcResult result) {
        String header = result.getResponse().getHeader("Set-Cookie");
        assertThat(header).isNotNull();
        for (String part : header.split(";")) {
            String trimmed = part.trim();
            if (trimmed.startsWith("rjp_chat_session=")) {
                return trimmed.substring("rjp_chat_session=".length());
            }
        }
        throw new AssertionError("Missing rjp_chat_session cookie in Set-Cookie: " + header);
    }
}
