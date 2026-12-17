package com.remotejobplatform.jobservice.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.remotejobplatform.jobservice.exception.ApiException;

class ChatSettingsCryptoTest {

    private static final String KEY =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void encryptsAndDecryptsWithRandomNonce() {
        ChatSettingsCrypto crypto = new ChatSettingsCrypto(KEY);

        String first = crypto.encrypt("sk-secret-1234");
        String second = crypto.encrypt("sk-secret-1234");

        assertThat(first).isNotBlank().isNotEqualTo("sk-secret-1234").isNotEqualTo(second);
        assertThat(crypto.decrypt(first)).isEqualTo("sk-secret-1234");
        assertThat(crypto.decrypt(second)).isEqualTo("sk-secret-1234");
        assertThat(crypto.encrypt("")).isNull();
        assertThat(crypto.decrypt(null)).isEmpty();
    }

    @Test
    void rejectsMissingOrInvalidKey() {
        ChatSettingsCrypto missing = new ChatSettingsCrypto("");
        assertThat(missing.isConfigured()).isFalse();
        assertThatThrownBy(() -> missing.encrypt("sk-test"))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo("chat.settings_encryption_not_configured"));

        assertThatThrownBy(() -> new ChatSettingsCrypto("not-base64!!!"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTamperedCiphertext() {
        ChatSettingsCrypto crypto = new ChatSettingsCrypto(KEY);
        String encrypted = crypto.encrypt("sk-secret-1234");
        String tampered = encrypted.substring(0, encrypted.length() - 2) + "AA";

        assertThatThrownBy(() -> crypto.decrypt(tampered))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo("chat.settings_decryption_failed"));
    }
}
