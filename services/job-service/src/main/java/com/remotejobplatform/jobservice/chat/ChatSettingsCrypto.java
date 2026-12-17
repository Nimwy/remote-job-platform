package com.remotejobplatform.jobservice.chat;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.remotejobplatform.jobservice.exception.ApiException;

/**
 * Mã hoá API key của Admin AI settings bằng AES-256-GCM.
 * Key lấy từ env CHAT_SETTINGS_ENC_KEY (base64 32 byte), không lưu trong DB.
 */
@Component
public class ChatSettingsCrypto {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey secretKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public ChatSettingsCrypto(@Value("${app.chat.settings-enc-key:}") String encodedKey) {
        if (encodedKey == null || encodedKey.isBlank()) {
            this.secretKey = null;
            return;
        }
        try {
            byte[] keyBytes = Base64.getDecoder().decode(encodedKey.trim());
            if (keyBytes.length != 32) {
                throw new IllegalArgumentException("key must be 32 bytes");
            }
            this.secretKey = new SecretKeySpec(keyBytes, "AES");
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(
                    "CHAT_SETTINGS_ENC_KEY phải là chuỗi base64 của 32 byte (openssl rand -base64 32)");
        }
    }

    public boolean isConfigured() {
        return secretKey != null;
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return null;
        }
        if (secretKey == null) {
            throw new ApiException(503, "chat.settings_encryption_not_configured",
                    "Chưa cấu hình CHAT_SETTINGS_ENC_KEY để mã hoá API key");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException ex) {
            throw new ApiException(500, "chat.settings_encryption_failed",
                    "Không mã hoá được API key");
        }
    }

    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isBlank()) {
            return "";
        }
        if (secretKey == null) {
            throw new ApiException(503, "chat.settings_encryption_not_configured",
                    "Chưa cấu hình CHAT_SETTINGS_ENC_KEY để giải mã API key");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(ciphertext.trim());
            if (combined.length <= IV_BYTES) {
                throw new GeneralSecurityException("invalid payload");
            }
            byte[] iv = new byte[IV_BYTES];
            byte[] encrypted = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            System.arraycopy(combined, IV_BYTES, encrypted, 0, encrypted.length);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new ApiException(500, "chat.settings_decryption_failed",
                    "Không giải mã được API key đã lưu");
        }
    }
}
