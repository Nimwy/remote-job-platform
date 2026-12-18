package com.remotejobplatform.jobservice.chat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.chat.dto.ChatHistoryResponse;
import com.remotejobplatform.jobservice.chat.dto.Citation;
import com.remotejobplatform.jobservice.entity.ChatConversationEntity;
import com.remotejobplatform.jobservice.entity.ChatMessageEntity;
import com.remotejobplatform.jobservice.repository.ChatConversationRepository;
import com.remotejobplatform.jobservice.repository.ChatMessageRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Nguồn lưu lịch sử chat duy nhất: conversation + messages trong PostgreSQL.
 * Không lưu lịch sử ở localStorage; backend tự lấy history từ DB cho LLM.
 */
@Service
public class ChatHistoryService {

    private static final Logger log = LoggerFactory.getLogger(ChatHistoryService.class);
    private static final int HARD_MAX_MESSAGES = 100;
    private static final int MIN_MAX_MESSAGES = 2;

    private final ChatConversationRepository conversationRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatProperties properties;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    public ChatHistoryService(ChatConversationRepository conversationRepository,
                              ChatMessageRepository messageRepository,
                              ChatProperties properties) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.properties = properties;
    }

    /**
     * Xác định conversation cho request mới. Cookie hợp lệ + còn chỗ (đủ 2 message cho lượt mới)
     * thì dùng tiếp; còn lại tạo conversation UUID mới (chưa ghi DB tới khi saveTurn).
     */
    public ChatSession resolveSession(UUID cookieConversationId) {
        int maxMessages = maxMessages();
        if (cookieConversationId != null) {
            try {
                Optional<ChatConversationEntity> existing =
                        conversationRepository.findById(cookieConversationId);
                if (existing.isPresent()) {
                    ChatConversationEntity conversation = existing.get();
                    if (conversation.getClosedAt() == null
                            && conversation.getMessageCount() + 2 <= maxMessages) {
                        int maxHistory = Math.max(0, properties.getMaxHistory());
                        List<ChatMessageEntity> all =
                                messageRepository.findByConversationIdOrderByIdAsc(conversation.getId());
                        List<ChatMessageEntity> tail = all.size() <= maxHistory
                                ? all
                                : all.subList(all.size() - maxHistory, all.size());
                        return new ChatSession(conversation.getId(), false, toStoredMessages(tail));
                    }
                }
            } catch (RuntimeException ex) {
                log.warn("Cannot resolve chat session from database: {}", ex.getMessage());
            }
        }
        return new ChatSession(UUID.randomUUID(), true, List.of());
    }

    /** Lịch sử công khai cho widget (không trả system prompt/tool trace/metadata nội bộ). */
    public ChatHistoryResponse loadHistory(UUID conversationId) {
        if (conversationId == null) {
            return new ChatHistoryResponse(List.of());
        }
        try {
            if (conversationRepository.findById(conversationId).isEmpty()) {
                return new ChatHistoryResponse(List.of());
            }
            List<ChatHistoryResponse.ChatHistoryMessage> messages = messageRepository
                    .findByConversationIdOrderByIdAsc(conversationId)
                    .stream()
                    .map(message -> new ChatHistoryResponse.ChatHistoryMessage(
                            message.getRole(),
                            message.getContent(),
                            parseCitations(message.getCitations()),
                            message.getCreatedAt()))
                    .toList();
            return new ChatHistoryResponse(messages);
        } catch (RuntimeException ex) {
            log.warn("Cannot load chat history: {}", ex.getMessage());
            return new ChatHistoryResponse(List.of());
        }
    }

    @Transactional
    public void saveTurn(SaveTurnRequest request) {
        if (request == null || request.conversationId() == null || request.metadata() == null) {
            return;
        }
        TurnMetadata metadata = request.metadata();
        int maxMessages = maxMessages();
        ChatConversationEntity conversation = conversationRepository.findById(request.conversationId())
                .orElseGet(() -> {
                    ChatConversationEntity created = new ChatConversationEntity();
                    created.setId(request.conversationId());
                    created.setMessageCount(0);
                    created.setLastDegraded(false);
                    return created;
                });
        int nextCount = conversation.getMessageCount() + 2;
        conversation.setLocale(request.locale());
        conversation.setProvider(metadata.provider());
        conversation.setModel(metadata.model());
        conversation.setPromptProfile(metadata.promptProfile());
        conversation.setMessageCount(nextCount);
        conversation.setLastMode(metadata.mode());
        conversation.setLastDegraded(metadata.degraded());
        if (nextCount >= maxMessages) {
            conversation.setClosedAt(Instant.now());
        }
        // flush trước để FK conversation tồn tại trước khi insert messages.
        conversationRepository.saveAndFlush(conversation);

        ChatMessageEntity userMessage = new ChatMessageEntity();
        userMessage.setConversationId(conversation.getId());
        userMessage.setRole("user");
        userMessage.setContent(request.userMessage());
        userMessage.setLocale(request.locale());

        ChatMessageEntity assistantMessage = new ChatMessageEntity();
        assistantMessage.setConversationId(conversation.getId());
        assistantMessage.setRole("assistant");
        assistantMessage.setContent(request.assistantAnswer());
        assistantMessage.setCitations(request.citations() == null || request.citations().isEmpty()
                ? null
                : toJson(request.citations()));
        assistantMessage.setProvider(metadata.provider());
        assistantMessage.setModel(metadata.model());
        assistantMessage.setPromptProfile(metadata.promptProfile());
        assistantMessage.setLocale(request.locale());
        assistantMessage.setMode(metadata.mode());
        assistantMessage.setDegraded(metadata.degraded());
        long clippedLatency = Math.max(0, Math.min(metadata.latencyMs(), Integer.MAX_VALUE));
        assistantMessage.setLatencyMs((int) clippedLatency);
        assistantMessage.setSystemPrompt(metadata.systemPrompt());
        assistantMessage.setToolTrace(metadata.toolTrace() == null || metadata.toolTrace().isEmpty()
                ? null
                : toJson(metadata.toolTrace()));
        assistantMessage.setRequestMeta(metadata.requestMeta() == null || metadata.requestMeta().isEmpty()
                ? null
                : toJson(metadata.requestMeta()));
        messageRepository.saveAll(List.of(userMessage, assistantMessage));
    }

    private int maxMessages() {
        int configured = properties.getMaxConversationMessages();
        if (configured <= 0) {
            return HARD_MAX_MESSAGES;
        }
        return Math.max(MIN_MAX_MESSAGES, Math.min(configured, HARD_MAX_MESSAGES));
    }

    private List<StoredMessage> toStoredMessages(List<ChatMessageEntity> entities) {
        return entities.stream()
                .map(entity -> new StoredMessage(
                        entity.getRole(),
                        entity.getContent(),
                        parseCitations(entity.getCitations())))
                .toList();
    }

    private List<Citation> parseCitations(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isArray()) {
                return List.of();
            }
            List<Citation> citations = new ArrayList<>();
            for (JsonNode item : root) {
                if (item == null || !item.isObject()) {
                    continue;
                }
                JsonNode idNode = item.get("id");
                if (idNode == null || !idNode.isNumber()) {
                    continue;
                }
                JsonNode titleNode = item.get("title");
                JsonNode urlNode = item.get("url");
                citations.add(new Citation(
                        idNode.asLong(),
                        titleNode == null || titleNode.isNull() ? null : titleNode.asText(),
                        urlNode == null || urlNode.isNull() ? null : urlNode.asText()));
            }
            return citations;
        } catch (RuntimeException ex) {
            log.warn("Cannot parse chat citations JSON: {}", ex.getMessage());
            return List.of();
        }
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (RuntimeException ex) {
            log.warn("Cannot serialize chat history JSON: {}", ex.getMessage());
            return null;
        }
    }

    public record ChatSession(
            UUID conversationId,
            boolean newConversation,
            List<StoredMessage> history
    ) {
        public ChatSession {
            history = history == null ? List.of() : List.copyOf(history);
        }

        public static ChatSession ephemeral() {
            return new ChatSession(null, false, List.of());
        }
    }

    public record StoredMessage(
            String role,
            String content,
            List<Citation> citations
    ) {
        public StoredMessage {
            citations = citations == null ? List.of() : List.copyOf(citations);
        }
    }

    public record TurnMetadata(
            String provider,
            String model,
            String promptProfile,
            String mode,
            boolean degraded,
            long latencyMs,
            String systemPrompt,
            List<ChatToolCallingService.ToolTraceEntry> toolTrace,
            Map<String, Object> requestMeta
    ) {
        public TurnMetadata {
            toolTrace = toolTrace == null ? List.of() : List.copyOf(toolTrace);
            requestMeta = requestMeta == null ? Map.of() : Map.copyOf(requestMeta);
        }
    }

    public record SaveTurnRequest(
            UUID conversationId,
            String locale,
            String userMessage,
            String assistantAnswer,
            List<Citation> citations,
            TurnMetadata metadata
    ) {
    }
}
