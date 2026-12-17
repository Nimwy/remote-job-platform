package com.remotejobplatform.jobservice.chat;

import java.net.URI;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.chat.ChatProvider.ChatProviderException;
import com.remotejobplatform.jobservice.chat.dto.ChatSettingsRequest;
import com.remotejobplatform.jobservice.chat.dto.ChatSettingsResponse;
import com.remotejobplatform.jobservice.chat.dto.ChatSettingsTestResponse;
import com.remotejobplatform.jobservice.entity.ChatSettingsEntity;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.repository.ChatSettingsRepository;

@Service
public class ChatSettingsService {

    private static final Logger log = LoggerFactory.getLogger(ChatSettingsService.class);

    static final int SETTINGS_ID = 1;
    private static final Set<String> SUPPORTED_PROVIDERS =
            Set.of("ollama", "openai", "deepseek", "gemini", "custom");
    private static final Set<String> API_KEY_REQUIRED_PROVIDERS =
            Set.of("openai", "deepseek", "gemini");

    private final ChatSettingsRepository repository;
    private final ChatSettingsCrypto crypto;
    private final ChatProviderFactory providerFactory;
    private final ChatProperties properties;

    public ChatSettingsService(ChatSettingsRepository repository,
                               ChatSettingsCrypto crypto,
                               ChatProviderFactory providerFactory,
                               ChatProperties properties) {
        this.repository = repository;
        this.crypto = crypto;
        this.providerFactory = providerFactory;
        this.properties = properties;
    }

    public record ResolvedChatSettings(String source, ChatProviderConfig config) {
    }

    /**
     * Cấu hình runtime theo thứ tự:
     * 1. DB row (nếu enabled=true dùng DB; nếu enabled=false thì tắt/stub)
     * 2. Env CHAT_* (nếu CHAT_ENABLED=true)
     * 3. Stub
     */
    public ResolvedChatSettings resolve() {
        Optional<ChatSettingsEntity> existing = repository.findById(SETTINGS_ID);
        if (existing.isPresent()) {
            ChatSettingsEntity entity = existing.get();
            if (!entity.isEnabled()) {
                return new ResolvedChatSettings("db", null);
            }
            String apiKey = decryptStoredKey(entity.getApiKeyEncrypted());
            ChatProviderConfig config = new ChatProviderConfig(
                    entity.getProvider(),
                    entity.getBaseUrl(),
                    entity.getModel(),
                    apiKey,
                    properties.getTimeoutMs(),
                    entity.isToolCallingEnabled()
            );
            return new ResolvedChatSettings("db", config);
        }
        if (properties.isEnabled()) {
            ChatProviderConfig config = new ChatProviderConfig(
                    properties.getProvider(),
                    properties.getBaseUrl(),
                    properties.getModel(),
                    properties.getApiKey() == null ? "" : properties.getApiKey(),
                    properties.getTimeoutMs(),
                    properties.isToolCallingEnabled()
            );
            return new ResolvedChatSettings("env", config);
        }
        return new ResolvedChatSettings("stub", null);
    }

    public ChatSettingsResponse getForAdmin() {
        Optional<ChatSettingsEntity> existing = repository.findById(SETTINGS_ID);
        if (existing.isPresent()) {
            ChatSettingsEntity entity = existing.get();
            boolean hasKey = hasText(entity.getApiKeyEncrypted());
            String masked = hasKey ? maskStoredKey(entity.getApiKeyEncrypted()) : null;
            return new ChatSettingsResponse(
                    entity.getProvider(),
                    entity.getBaseUrl(),
                    entity.getModel(),
                    entity.isEnabled(),
                    entity.isToolCallingEnabled(),
                    hasKey,
                    masked,
                    "db",
                    entity.getUpdatedAt()
            );
        }
        if (properties.isEnabled()) {
            boolean hasKey = hasText(properties.getApiKey());
            return new ChatSettingsResponse(
                    properties.getProvider(),
                    properties.getBaseUrl(),
                    properties.getModel(),
                    true,
                    properties.isToolCallingEnabled(),
                    hasKey,
                    hasKey ? maskKey(properties.getApiKey()) : null,
                    "env",
                    null
            );
        }
        return new ChatSettingsResponse(
                properties.getProvider(),
                properties.getBaseUrl(),
                properties.getModel(),
                false,
                properties.isToolCallingEnabled(),
                false,
                null,
                "stub",
                null
        );
    }

    public ChatSettingsTestResponse test(ChatSettingsRequest request) {
        String provider = normalizeProvider(request.provider());
        String baseUrl = validateBaseUrl(request.baseUrl());
        String model = requireModel(request.model());
        ChatSettingsEntity existing = repository.findById(SETTINGS_ID).orElse(null);
        String apiKey = resolveApiKey(provider, request.apiKey(), existing);
        requireApiKeyWhenNeeded(provider, apiKey);

        ChatProviderConfig config = new ChatProviderConfig(
                provider, baseUrl, model, apiKey, properties.getTimeoutMs());
        long started = System.nanoTime();
        testProvider(config);
        long latencyMs = Math.max(0, (System.nanoTime() - started) / 1_000_000);
        return new ChatSettingsTestResponse(true, latencyMs, "Kết nối thành công");
    }

    @Transactional
    public ChatSettingsResponse save(ChatSettingsRequest request, Long adminUserId) {
        String provider = normalizeProvider(request.provider());
        String baseUrl = validateBaseUrl(request.baseUrl());
        String model = requireModel(request.model());
        ChatSettingsEntity existing = repository.findById(SETTINGS_ID).orElse(null);
        String apiKey = resolveApiKey(provider, request.apiKey(), existing);
        requireApiKeyWhenNeeded(provider, apiKey);
        boolean enabled = request.enabled() == null || request.enabled();
        boolean toolCallingEnabled = request.toolCallingEnabled() != null
                ? request.toolCallingEnabled()
                : (existing != null ? existing.isToolCallingEnabled() : true);

        if (hasText(apiKey) && !crypto.isConfigured()) {
            throw new ApiException(503, "chat.settings_encryption_not_configured",
                    "Chưa cấu hình CHAT_SETTINGS_ENC_KEY để lưu API key");
        }

        ChatProviderConfig config = new ChatProviderConfig(
                provider, baseUrl, model, apiKey, properties.getTimeoutMs(), toolCallingEnabled);
        // Bắt buộc test kết nối thành công trước khi ghi DB.
        testProvider(config);

        ChatSettingsEntity entity = existing != null ? existing : new ChatSettingsEntity();
        entity.setId(SETTINGS_ID);
        entity.setProvider(provider);
        entity.setBaseUrl(baseUrl);
        entity.setModel(model);
        entity.setApiKeyEncrypted(hasText(apiKey) ? crypto.encrypt(apiKey) : null);
        entity.setEnabled(enabled);
        entity.setToolCallingEnabled(toolCallingEnabled);
        entity.setUpdatedAt(Instant.now());
        entity.setUpdatedBy(adminUserId);
        repository.save(entity);
        return getForAdmin();
    }

    @Transactional
    public ChatSettingsResponse reset() {
        repository.findById(SETTINGS_ID).ifPresent(repository::delete);
        return getForAdmin();
    }

    private void testProvider(ChatProviderConfig config) {
        try {
            providerFactory.create(config).ping();
        } catch (ChatProviderException ex) {
            log.warn("Chat settings test failed provider={} reason={}",
                    config.provider(), ex.getMessage());
            String detail = ex.getMessage() == null ? "" : ex.getMessage().replaceAll("\\s+", " ").trim();
            if (detail.length() > 120) {
                detail = detail.substring(0, 120);
            }
            String message = detail.isBlank()
                    ? "Không kết nối được tới model đã chọn"
                    : "Không kết nối được tới model đã chọn: " + detail;
            throw new ApiException(422, "chat.test_failed", message);
        }
    }

    private String resolveApiKey(String provider, String suppliedKey, ChatSettingsEntity existing) {
        if (hasText(suppliedKey)) {
            return suppliedKey.trim();
        }
        if (existing != null
                && provider.equalsIgnoreCase(existing.getProvider())
                && hasText(existing.getApiKeyEncrypted())) {
            return decryptStoredKey(existing.getApiKeyEncrypted());
        }
        if (provider.equalsIgnoreCase(properties.getProvider()) && hasText(properties.getApiKey())) {
            return properties.getApiKey().trim();
        }
        return "";
    }

    private void requireApiKeyWhenNeeded(String provider, String apiKey) {
        if (API_KEY_REQUIRED_PROVIDERS.contains(provider) && !hasText(apiKey)) {
            throw new ApiException(422, "chat.api_key_required",
                    "Vui lòng nhập API key cho provider này");
        }
    }

    private String normalizeProvider(String provider) {
        String normalized = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_PROVIDERS.contains(normalized)) {
            throw new ApiException(422, "chat.invalid_provider",
                    "Provider không hợp lệ");
        }
        return normalized;
    }

    private String validateBaseUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (scheme == null
                    || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null
                    || uri.getHost().isBlank()
                    || uri.getUserInfo() != null) {
                throw new IllegalArgumentException("invalid base url");
            }
        } catch (IllegalArgumentException ex) {
            throw new ApiException(422, "chat.invalid_base_url",
                    "Base URL phải là URL http/https hợp lệ");
        }
        return value;
    }

    private String requireModel(String model) {
        if (!hasText(model)) {
            throw new ApiException(422, "chat.invalid_model", "Model không được để trống");
        }
        return model.trim();
    }

    private String decryptStoredKey(String encrypted) {
        if (!hasText(encrypted)) {
            return "";
        }
        return crypto.decrypt(encrypted);
    }

    private String maskStoredKey(String encrypted) {
        try {
            return maskKey(crypto.decrypt(encrypted));
        } catch (RuntimeException ex) {
            log.warn("Cannot decrypt stored chat api key for masking: {}", ex.getMessage());
            return "••••••••";
        }
    }

    private String maskKey(String key) {
        if (!hasText(key)) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() <= 4) {
            return "••••";
        }
        return "••••" + trimmed.substring(trimmed.length() - 4);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
