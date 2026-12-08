package com.remotejobplatform.authservice.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.authservice.entity.Session;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.repository.SessionRepository;
import com.remotejobplatform.authservice.repository.UserRepository;

@Service
public class RefreshTokenService {

    private static final Duration SESSION_TTL = Duration.ofDays(7);

    private final SessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    public RefreshTokenService(SessionRepository sessionRepository, UserRepository userRepository) {
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public String createSession(User user) {
        sessionRepository.deleteExpired(Instant.now());

        String rawToken = generateToken();
        Session session = new Session(user, sha256(rawToken), Instant.now().plus(SESSION_TTL));
        sessionRepository.save(session);
        return rawToken;
    }

    @Transactional
    public Rotation rotate(String rawToken) {
        String tokenHash = sha256(rawToken);
        Session session = sessionRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ApiException(
                        401, "auth.invalid_session", "Phiên đăng nhập không hợp lệ"));

        if (session.getExpiresAt().isBefore(Instant.now())) {
            sessionRepository.deleteByTokenHash(tokenHash);
            throw new ApiException(401, "auth.session_expired", "Phiên đăng nhập đã hết hạn");
        }

        User user = userRepository.findById(session.getUser().getId())
                .orElseThrow(() -> new ApiException(
                        401, "auth.user_not_found", "Người dùng không tồn tại"));

        if (user.getStatus() == User.Status.BLOCKED) {
            throw new ApiException(401, "auth.user_blocked", "Tài khoản đã bị khoá");
        }

        sessionRepository.deleteByTokenHash(tokenHash);
        String newRawToken = createSession(user);
        return new Rotation(user, newRawToken);
    }

    @Transactional
    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        sessionRepository.deleteByTokenHash(sha256(rawToken));
    }

    @Transactional
    public void deleteForUser(Long userId) {
        sessionRepository.deleteForUser(userId);
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sha256(String rawToken) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record Rotation(User user, String refreshToken) {
    }
}
