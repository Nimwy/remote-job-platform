package com.remotejobplatform.authservice.service;

import java.util.Locale;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nimbusds.jwt.JWTClaimsSet;
import com.remotejobplatform.authservice.dto.AuthDtos.LoginRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.LoginResult;
import com.remotejobplatform.authservice.dto.AuthDtos.RegisterRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.UserResponse;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.repository.UserRepository;
import com.remotejobplatform.authservice.security.JwtService;

import io.micrometer.core.instrument.MeterRegistry;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final MeterRegistry meterRegistry;

    public AuthService(UserRepository userRepository,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService,
                       PasswordEncoder passwordEncoder,
                       MeterRegistry meterRegistry) {
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        try {
            UserResponse response = doRegister(request);
            meterRegistry.counter("auth.register", "outcome", "success").increment();
            return response;
        } catch (ApiException ex) {
            meterRegistry.counter("auth.register", "outcome", "rejected").increment();
            throw ex;
        }
    }

    private UserResponse doRegister(RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmail(email)) {
            throw new ApiException(409, "auth.email_exists", "Email đã được đăng ký");
        }

        User user = new User(
                User.Role.HR,
                request.name().trim(),
                email,
                passwordEncoder.encode(request.password()),
                request.companyName().trim(),
                User.Status.PENDING
        );

        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(409, "auth.email_exists", "Email đã được đăng ký");
        }

        return toResponse(user);
    }

    @Transactional
    public LoginResult login(LoginRequest request) {
        try {
            LoginResult result = authenticate(request);
            meterRegistry.counter("auth.login", "outcome", "success").increment();
            return result;
        } catch (ApiException ex) {
            meterRegistry.counter("auth.login", "outcome", loginOutcome(ex.getCode())).increment();
            throw ex;
        }
    }

    private static String loginOutcome(String code) {
        return switch (code) {
            case "auth.user_blocked" -> "blocked";
            case "auth.invalid_credentials" -> "invalid_credentials";
            default -> "error";
        };
    }

    private LoginResult authenticate(LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ApiException(
                        401, "auth.invalid_credentials", "Email hoặc mật khẩu không đúng"));

        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ApiException(401, "auth.invalid_credentials", "Email hoặc mật khẩu không đúng");
        }

        if (user.getStatus().isBlockedLike()) {
            throw new ApiException(401, "auth.user_blocked", "Tài khoản đã bị khoá");
        }

        return startSession(user);
    }

    /**
     * Cấp access + refresh token cho user đã xác thực (password hoặc Google).
     */
    @Transactional
    public LoginResult startSession(User user) {
        String accessToken = jwtService.issueAccessToken(user);
        String refreshToken = refreshTokenService.createSession(user);
        return new LoginResult(toResponse(user), accessToken, refreshToken);
    }

    @Transactional
    public LoginResult refresh(String rawRefreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(rawRefreshToken);
        String accessToken = jwtService.issueAccessToken(rotation.user());
        return new LoginResult(toResponse(rotation.user()), accessToken, rotation.refreshToken());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revoke(rawRefreshToken);
    }

    /**
     * Đổi mật khẩu: verify mật khẩu hiện tại, cập nhật hash, thu hồi mọi phiên.
     * Thu hồi phiên là cải thiện so với Python: mật khẩu đổi thì token cũ không dùng tiếp được.
     */
    @Transactional
    public void changePassword(String accessToken, String currentPassword, String newPassword) {
        JWTClaimsSet claims = jwtService.parseAccessToken(accessToken);

        Long userId;
        try {
            userId = Long.parseLong(claims.getSubject());
        } catch (RuntimeException ex) {
            throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(
                        401, "auth.user_not_found", "Người dùng không tồn tại"));

        if (user.getPasswordHash() == null) {
            throw new ApiException(400, "auth.no_password", "Tài khoản không có mật khẩu");
        }
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(400, "auth.invalid_current_password", "Mật khẩu hiện tại không đúng");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new ApiException(400, "auth.password_unchanged", "Mật khẩu mới phải khác mật khẩu hiện tại");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        refreshTokenService.deleteForUser(user.getId());
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(String accessToken) {
        JWTClaimsSet claims = jwtService.parseAccessToken(accessToken);

        Long userId;
        try {
            userId = Long.parseLong(claims.getSubject());
        } catch (RuntimeException ex) {
            throw new ApiException(401, "auth.invalid_token", "Token không hợp lệ");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(
                        401, "auth.user_not_found", "Người dùng không tồn tại"));

        if (user.getStatus().isBlockedLike()) {
            throw new ApiException(401, "auth.user_blocked", "Tài khoản đã bị khoá");
        }

        return toResponse(user);
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getRole().name().toLowerCase(Locale.ROOT),
                user.getName(),
                user.getEmail(),
                user.getCompanyName(),
                user.getAvatar(),
                user.getStatus().name().toLowerCase(Locale.ROOT),
                user.getCreatedAt()
        );
    }
}
