package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.chat.dto.ChatSettingsResponse;
import com.remotejobplatform.jobservice.entity.ChatSettingsEntity;
import com.remotejobplatform.jobservice.repository.ChatSettingsRepository;

class ChatSettingsServiceTest {

    private ChatSettingsRepository repository;
    private ChatSettingsCrypto crypto;
    private ChatProviderFactory providerFactory;
    private ChatProperties properties;
    private ChatSettingsService service;

    @BeforeEach
    void setUp() {
        repository = mock(ChatSettingsRepository.class);
        crypto = mock(ChatSettingsCrypto.class);
        providerFactory = mock(ChatProviderFactory.class);
        properties = new ChatProperties();
        properties.setEnabled(false);
        properties.setProvider("ollama");
        properties.setBaseUrl("http://localhost:11434/v1");
        properties.setModel("qwen2.5:3b");
        service = new ChatSettingsService(repository, crypto, providerFactory, properties);
    }

    @Test
    void resolvesStubWhenNoDbRowAndEnvDisabled() {
        when(repository.findById(ChatSettingsService.SETTINGS_ID)).thenReturn(Optional.empty());

        ChatSettingsService.ResolvedChatSettings resolved = service.resolve();

        assertThat(resolved.source()).isEqualTo("stub");
        assertThat(resolved.config()).isNull();
        ChatSettingsResponse response = service.getForAdmin();
        assertThat(response.source()).isEqualTo("stub");
        assertThat(response.enabled()).isFalse();
        assertThat(response.apiKeyConfigured()).isFalse();
    }

    @Test
    void resolvesEnvWhenNoDbRowAndEnvEnabled() {
        properties.setEnabled(true);
        properties.setProvider("openai");
        properties.setBaseUrl("https://api.openai.com/v1");
        properties.setModel("gpt-4o-mini");
        properties.setApiKey("sk-env-secret-1234");
        when(repository.findById(ChatSettingsService.SETTINGS_ID)).thenReturn(Optional.empty());

        ChatSettingsService.ResolvedChatSettings resolved = service.resolve();

        assertThat(resolved.source()).isEqualTo("env");
        assertThat(resolved.config()).isNotNull();
        assertThat(resolved.config().provider()).isEqualTo("openai");
        assertThat(resolved.config().apiKey()).isEqualTo("sk-env-secret-1234");
        assertThat(resolved.config().toolCallingEnabled()).isTrue();

        ChatSettingsResponse response = service.getForAdmin();
        assertThat(response.source()).isEqualTo("env");
        assertThat(response.enabled()).isTrue();
        assertThat(response.apiKeyConfigured()).isTrue();
        assertThat(response.apiKeyMasked()).endsWith("1234").doesNotContain("sk-env-secret");
    }

    @Test
    void resolvesDbConfigWhenEnabled() {
        ChatSettingsEntity entity = new ChatSettingsEntity();
        entity.setId(ChatSettingsService.SETTINGS_ID);
        entity.setProvider("deepseek");
        entity.setBaseUrl("https://api.deepseek.com/v1");
        entity.setModel("deepseek-chat");
        entity.setApiKeyEncrypted("encrypted-key");
        entity.setEnabled(true);
        when(repository.findById(ChatSettingsService.SETTINGS_ID)).thenReturn(Optional.of(entity));
        when(crypto.decrypt("encrypted-key")).thenReturn("sk-db-secret-9876");

        ChatSettingsService.ResolvedChatSettings resolved = service.resolve();

        assertThat(resolved.source()).isEqualTo("db");
        assertThat(resolved.config()).isNotNull();
        assertThat(resolved.config().provider()).isEqualTo("deepseek");
        assertThat(resolved.config().apiKey()).isEqualTo("sk-db-secret-9876");
        assertThat(resolved.config().toolCallingEnabled()).isTrue();

        ChatSettingsResponse response = service.getForAdmin();
        assertThat(response.source()).isEqualTo("db");
        assertThat(response.enabled()).isTrue();
        assertThat(response.apiKeyConfigured()).isTrue();
        assertThat(response.apiKeyMasked()).endsWith("9876").doesNotContain("sk-db-secret");
    }

    @Test
    void resolvesToolCallingFlagFromEnvAndDb() {
        properties.setEnabled(true);
        properties.setToolCallingEnabled(false);
        when(repository.findById(ChatSettingsService.SETTINGS_ID)).thenReturn(Optional.empty());

        assertThat(service.resolve().config().toolCallingEnabled()).isFalse();
        assertThat(service.getForAdmin().toolCallingEnabled()).isFalse();

        properties.setToolCallingEnabled(true);
        ChatSettingsEntity entity = new ChatSettingsEntity();
        entity.setId(ChatSettingsService.SETTINGS_ID);
        entity.setProvider("openai");
        entity.setBaseUrl("https://api.openai.com/v1");
        entity.setModel("gpt-4o-mini");
        entity.setApiKeyEncrypted("encrypted-key");
        entity.setEnabled(true);
        entity.setToolCallingEnabled(false);
        when(repository.findById(ChatSettingsService.SETTINGS_ID)).thenReturn(Optional.of(entity));
        when(crypto.decrypt("encrypted-key")).thenReturn("sk-db-secret-9876");

        assertThat(service.resolve().config().toolCallingEnabled()).isFalse();
        assertThat(service.getForAdmin().toolCallingEnabled()).isFalse();
    }

    @Test
    void disabledDbRowTurnsChatOffEvenWhenEnvIsEnabled() {
        properties.setEnabled(true);
        properties.setApiKey("sk-env-secret-1234");
        ChatSettingsEntity entity = new ChatSettingsEntity();
        entity.setId(ChatSettingsService.SETTINGS_ID);
        entity.setProvider("openai");
        entity.setBaseUrl("https://api.openai.com/v1");
        entity.setModel("gpt-4o-mini");
        entity.setEnabled(false);
        when(repository.findById(ChatSettingsService.SETTINGS_ID)).thenReturn(Optional.of(entity));

        ChatSettingsService.ResolvedChatSettings resolved = service.resolve();

        assertThat(resolved.source()).isEqualTo("db");
        assertThat(resolved.config()).isNull();
        assertThat(service.getForAdmin().enabled()).isFalse();
    }
}
