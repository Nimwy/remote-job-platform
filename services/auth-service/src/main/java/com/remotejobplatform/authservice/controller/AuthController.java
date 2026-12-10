package com.remotejobplatform.authservice.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.dto.AuthDtos.ChangePasswordRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.LoginRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.LoginResult;
import com.remotejobplatform.authservice.dto.AuthDtos.MessageResponse;
import com.remotejobplatform.authservice.dto.AuthDtos.RegisterRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.UserResponse;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.security.ClientIpResolver;
import com.remotejobplatform.authservice.security.RateLimiter;
import com.remotejobplatform.authservice.service.AuthCookieService;
import com.remotejobplatform.authservice.service.AuthService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthCookieService authCookieService;
    private final ClientIpResolver clientIpResolver;
    private final RateLimiter loginRateLimiter;
    private final RateLimiter registerRateLimiter;
    private final RateLimiter refreshRateLimiter;
    private final RateLimiter passwordRateLimiter;

    public AuthController(AuthService authService,
                          AuthCookieService authCookieService,
                          ClientIpResolver clientIpResolver,
                          RateLimiter loginRateLimiter,
                          RateLimiter registerRateLimiter,
                          RateLimiter refreshRateLimiter,
                          RateLimiter passwordRateLimiter) {
        this.authService = authService;
        this.authCookieService = authCookieService;
        this.clientIpResolver = clientIpResolver;
        this.loginRateLimiter = loginRateLimiter;
        this.registerRateLimiter = registerRateLimiter;
        this.refreshRateLimiter = refreshRateLimiter;
        this.passwordRateLimiter = passwordRateLimiter;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest payload,
                                                 HttpServletRequest request) {
        enforce(registerRateLimiter, "register", request);
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(payload));
    }

    @PostMapping("/login")
    public UserResponse login(@Valid @RequestBody LoginRequest payload,
                              HttpServletRequest request,
                              HttpServletResponse response) {
        enforce(loginRateLimiter, "login", request);
        LoginResult result = authService.login(payload);
        authCookieService.setAuthCookies(response, result.accessToken(), result.refreshToken());
        return result.user();
    }

    @PostMapping("/refresh")
    public MessageResponse refresh(HttpServletRequest request, HttpServletResponse response) {
        enforce(refreshRateLimiter, "refresh", request);
        String refreshToken = authCookieService.resolveRefreshToken(request);
        if (refreshToken == null) {
            throw new ApiException(401, "auth.invalid_session", "Phiên đăng nhập không hợp lệ");
        }

        LoginResult result = authService.refresh(refreshToken);
        authCookieService.setAuthCookies(response, result.accessToken(), result.refreshToken());
        return new MessageResponse("Đã làm mới phiên");
    }

    @PostMapping("/logout")
    public MessageResponse logout(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = authCookieService.resolveRefreshToken(request);
        if (refreshToken != null) {
            authService.logout(refreshToken);
        }
        authCookieService.clearAuthCookies(response);
        return new MessageResponse("Đã đăng xuất");
    }

    @PostMapping("/change-password")
    public MessageResponse changePassword(@Valid @RequestBody ChangePasswordRequest payload,
                                          HttpServletRequest request,
                                          HttpServletResponse response) {
        enforce(passwordRateLimiter, "change-password", request);

        String accessToken = authCookieService.resolveAccessToken(request);
        if (accessToken == null) {
            throw new ApiException(401, "auth.unauthorized", "Chưa đăng nhập");
        }

        authService.changePassword(accessToken, payload.currentPassword(), payload.newPassword());
        authCookieService.clearAuthCookies(response);
        return new MessageResponse("Đổi mật khẩu thành công, vui lòng đăng nhập lại");
    }

    @GetMapping("/me")
    public UserResponse me(HttpServletRequest request) {
        String accessToken = authCookieService.resolveAccessToken(request);
        if (accessToken == null) {
            throw new ApiException(401, "auth.unauthorized", "Chưa đăng nhập");
        }
        return authService.currentUser(accessToken);
    }

    private void enforce(RateLimiter limiter, String scope, HttpServletRequest request) {
        String key = scope + ":" + clientIpResolver.resolve(request);
        if (!limiter.tryAcquire(key)) {
            throw new ApiException(429, "rate_limit_exceeded", "Quá nhiều yêu cầu, vui lòng thử lại sau");
        }
    }
}
