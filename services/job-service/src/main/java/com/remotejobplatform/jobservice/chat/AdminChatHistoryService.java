package com.remotejobplatform.jobservice.chat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.chat.dto.AdminChatConversationDetailResponse;
import com.remotejobplatform.jobservice.chat.dto.AdminChatConversationSummaryResponse;
import com.remotejobplatform.jobservice.chat.dto.AdminChatMessageResponse;
import com.remotejobplatform.jobservice.chat.dto.Citation;
import com.remotejobplatform.jobservice.dto.PageResponse;
import com.remotejobplatform.jobservice.entity.ChatConversationEntity;
import com.remotejobplatform.jobservice.entity.ChatMessageEntity;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.exception.InvalidRequestException;
import com.remotejobplatform.jobservice.repository.ChatConversationRepository;
import com.remotejobplatform.jobservice.repository.ChatMessageRepository;

import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Query/delete lịch sử chat cho Admin. Chỉ dùng qua endpoint JWT ADMIN.
 */
@Service
public class AdminChatHistoryService {

    private static final Logger log = LoggerFactory.getLogger(AdminChatHistoryService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final int SUMMARY_EXCERPT_LENGTH = 200;
    private static final Set<String> PROMPT_PROFILES = Set.of("LOCAL", "EXTERNAL");
    private static final Set<String> MODES = Set.of(
            "RAG", "TOOL", "FOLLOW_UP", "DETAIL", "COMPARISON", "COUNT", "STATS", "RANKING", "LIST");
    private static final Set<String> PROVIDERS = Set.of(
            "ollama", "openai", "deepseek", "gemini", "custom", "stub");

    private final ChatConversationRepository conversationRepository;
    private final ChatMessageRepository messageRepository;
    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    public AdminChatHistoryService(ChatConversationRepository conversationRepository,
                                   ChatMessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminChatConversationSummaryResponse> list(String q,
                                                                  String provider,
                                                                  String model,
                                                                  String promptProfile,
                                                                  String mode,
                                                                  Boolean degraded,
                                                                  Boolean hasTools,
                                                                  String from,
                                                                  String to,
                                                                  int page,
                                                                  int pageSize) {
        validatePagination(page, pageSize);
        Instant fromInstant = parseInstant(from, "from");
        Instant toInstant = parseInstant(to, "to");
        if (fromInstant != null && toInstant != null && fromInstant.isAfter(toInstant)) {
            throw new InvalidRequestException("from", "from phải trước hoặc bằng to");
        }
        String providerFilter = normalizeProviderFilter(provider);
        String modelFilter = normalizeText(model);
        String profileFilter = normalizePromptProfileFilter(promptProfile);
        String modeFilter = normalizeModeFilter(mode);
        String keyword = normalizeText(q);

        List<Specification<ChatConversationEntity>> specs = new ArrayList<>();
        if (keyword != null) {
            specs.add(hasMessageContentLike(keyword));
        }
        if (providerFilter != null) {
            specs.add((root, query, cb) -> cb.equal(
                    cb.lower(root.get("provider")), providerFilter));
        }
        if (modelFilter != null) {
            specs.add((root, query, cb) -> cb.equal(
                    cb.lower(root.get("model")), modelFilter.toLowerCase(Locale.ROOT)));
        }
        if (profileFilter != null) {
            specs.add((root, query, cb) -> cb.equal(root.get("promptProfile"), profileFilter));
        }
        if (modeFilter != null) {
            specs.add(hasMessageMode(modeFilter));
        }
        if (degraded != null) {
            specs.add(hasDegradedMessage(degraded));
        }
        if (hasTools != null) {
            specs.add(hasToolMessage(hasTools));
        }
        if (fromInstant != null) {
            specs.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("updatedAt"), fromInstant));
        }
        if (toInstant != null) {
            specs.add((root, query, cb) -> cb.lessThanOrEqualTo(root.get("updatedAt"), toInstant));
        }

        Pageable pageable = PageRequest.of(
                page - 1,
                pageSize,
                Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id")));
        Page<ChatConversationEntity> conversations =
                conversationRepository.findAll(Specification.allOf(specs), pageable);

        List<UUID> ids = conversations.getContent().stream()
                .map(ChatConversationEntity::getId)
                .toList();
        Map<UUID, List<ChatMessageEntity>> messagesByConversation = new HashMap<>();
        if (!ids.isEmpty()) {
            for (ChatMessageEntity message :
                    messageRepository.findByConversationIdInOrderByConversationIdAscIdAsc(ids)) {
                messagesByConversation
                        .computeIfAbsent(message.getConversationId(), key -> new ArrayList<>())
                        .add(message);
            }
        }

        Page<AdminChatConversationSummaryResponse> mapped = conversations.map(conversation ->
                toSummary(conversation, messagesByConversation.getOrDefault(conversation.getId(), List.of())));
        return PageResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    public AdminChatConversationDetailResponse detail(UUID conversationId) {
        ChatConversationEntity conversation = requireConversation(conversationId);
        List<ChatMessageEntity> messages =
                messageRepository.findByConversationIdOrderByIdAsc(conversationId);
        boolean hasTools = messages.stream()
                .anyMatch(message -> "assistant".equals(message.getRole()) && hasText(message.getToolTrace()));
        boolean hasDegraded = messages.stream()
                .anyMatch(message -> "assistant".equals(message.getRole()) && message.isDegraded());
        List<AdminChatMessageResponse> responseMessages = messages.stream()
                .map(this::toMessageResponse)
                .toList();
        return new AdminChatConversationDetailResponse(
                conversation.getId().toString(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                conversation.getClosedAt(),
                conversation.getLocale(),
                conversation.getProvider(),
                conversation.getModel(),
                conversation.getPromptProfile(),
                conversation.getMessageCount(),
                conversation.getLastMode(),
                conversation.isLastDegraded(),
                hasDegraded,
                hasTools,
                responseMessages
        );
    }

    @Transactional
    public void delete(UUID conversationId) {
        ChatConversationEntity conversation = requireConversation(conversationId);
        messageRepository.deleteByConversationId(conversationId);
        conversationRepository.delete(conversation);
    }

    private ChatConversationEntity requireConversation(UUID conversationId) {
        return conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ApiException(
                        404, "chat.conversation_not_found", "Không tìm thấy hội thoại"));
    }

    private AdminChatConversationSummaryResponse toSummary(ChatConversationEntity conversation,
                                                           List<ChatMessageEntity> messages) {
        String firstMessage = null;
        String lastMessage = null;
        boolean hasTools = false;
        boolean hasDegraded = false;
        for (ChatMessageEntity message : messages) {
            if ("user".equals(message.getRole()) && firstMessage == null && hasText(message.getContent())) {
                firstMessage = truncate(message.getContent(), SUMMARY_EXCERPT_LENGTH);
            }
            if ("assistant".equals(message.getRole())) {
                if (hasText(message.getContent())) {
                    lastMessage = truncate(message.getContent(), SUMMARY_EXCERPT_LENGTH);
                }
                if (message.isDegraded()) {
                    hasDegraded = true;
                }
                if (hasText(message.getToolTrace())) {
                    hasTools = true;
                }
            }
        }
        return new AdminChatConversationSummaryResponse(
                conversation.getId().toString(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                conversation.getClosedAt(),
                conversation.getLocale(),
                conversation.getProvider(),
                conversation.getModel(),
                conversation.getPromptProfile(),
                conversation.getMessageCount(),
                conversation.getLastMode(),
                conversation.isLastDegraded(),
                hasDegraded,
                hasTools,
                firstMessage,
                lastMessage
        );
    }

    private AdminChatMessageResponse toMessageResponse(ChatMessageEntity message) {
        return new AdminChatMessageResponse(
                message.getId(),
                message.getRole(),
                message.getContent(),
                parseCitations(message.getCitations()),
                message.getProvider(),
                message.getModel(),
                message.getPromptProfile(),
                message.getLocale(),
                message.getMode(),
                message.isDegraded(),
                message.getLatencyMs(),
                message.getSystemPrompt(),
                parseJson(message.getToolTrace()),
                parseJson(message.getRequestMeta()),
                message.getCreatedAt()
        );
    }

    private Specification<ChatConversationEntity> hasMessageContentLike(String keyword) {
        String like = "%" + keyword.toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<ChatMessageEntity> message = subquery.from(ChatMessageEntity.class);
            subquery.select(message.get("id"));
            subquery.where(
                    cb.equal(message.get("conversationId"), root.get("id")),
                    cb.like(cb.lower(message.get("content")), like));
            return cb.exists(subquery);
        };
    }

    private Specification<ChatConversationEntity> hasMessageMode(String mode) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<ChatMessageEntity> message = subquery.from(ChatMessageEntity.class);
            subquery.select(message.get("id"));
            subquery.where(
                    cb.equal(message.get("conversationId"), root.get("id")),
                    cb.equal(message.get("mode"), mode));
            return cb.exists(subquery);
        };
    }

    private Specification<ChatConversationEntity> hasDegradedMessage(boolean degraded) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<ChatMessageEntity> message = subquery.from(ChatMessageEntity.class);
            subquery.select(message.get("id"));
            subquery.where(
                    cb.equal(message.get("conversationId"), root.get("id")),
                    cb.equal(message.get("role"), "assistant"),
                    cb.isTrue(message.get("degraded")));
            return degraded ? cb.exists(subquery) : cb.not(cb.exists(subquery));
        };
    }

    private Specification<ChatConversationEntity> hasToolMessage(boolean hasTools) {
        return (root, query, cb) -> {
            Subquery<Long> subquery = query.subquery(Long.class);
            Root<ChatMessageEntity> message = subquery.from(ChatMessageEntity.class);
            subquery.select(message.get("id"));
            subquery.where(
                    cb.equal(message.get("conversationId"), root.get("id")),
                    cb.equal(message.get("role"), "assistant"),
                    cb.isNotNull(message.get("toolTrace")));
            return hasTools ? cb.exists(subquery) : cb.not(cb.exists(subquery));
        };
    }

    private List<Citation> parseCitations(String json) {
        if (!hasText(json)) {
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

    private JsonNode parseJson(String json) {
        if (!hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (RuntimeException ex) {
            log.warn("Cannot parse chat history JSON: {}", ex.getMessage());
            return null;
        }
    }

    private Instant parseInstant(String value, String field) {
        String trimmed = normalizeText(value);
        if (trimmed == null) {
            return null;
        }
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException first) {
            try {
                return OffsetDateTime.parse(trimmed).toInstant();
            } catch (DateTimeParseException second) {
                throw new InvalidRequestException(field, "Giá trị thời gian không hợp lệ (ISO-8601)");
            }
        }
    }

    private String normalizeText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String normalizeProviderFilter(String value) {
        String normalized = normalizeText(value);
        if (normalized == null) {
            return null;
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (!PROVIDERS.contains(lower)) {
            throw new InvalidRequestException("provider", "Provider không hợp lệ");
        }
        return lower;
    }

    private String normalizePromptProfileFilter(String value) {
        String normalized = normalizeText(value);
        if (normalized == null) {
            return null;
        }
        String upper = normalized.toUpperCase(Locale.ROOT);
        if (!PROMPT_PROFILES.contains(upper)) {
            throw new InvalidRequestException("prompt_profile", "prompt_profile phải là LOCAL hoặc EXTERNAL");
        }
        return upper;
    }

    private String normalizeModeFilter(String value) {
        String normalized = normalizeText(value);
        if (normalized == null) {
            return null;
        }
        String upper = normalized.toUpperCase(Locale.ROOT);
        if (!MODES.contains(upper)) {
            throw new InvalidRequestException("mode", "Mode không hợp lệ");
        }
        return upper;
    }

    private void validatePagination(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new InvalidRequestException("page/page_size", "page/page_size không hợp lệ");
        }
    }

    private String truncate(String value, int max) {
        String cleaned = value.replaceAll("\\s+", " ").trim();
        return cleaned.length() <= max ? cleaned : cleaned.substring(0, max) + "...";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
