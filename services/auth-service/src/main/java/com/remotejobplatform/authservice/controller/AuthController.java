package com.remotejobplatform.authservice.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.dto.AuthDtos.LoginRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.LoginResult;
import com.remotejobplatform.authservice.dto.AuthDtos.MessageResponse;
import com.remotejobplatform.authservice.dto.AuthDtos.RegisterRequest;
import com.remotejobplatform.authservice.dto.AuthDtos.UserResponse;
import com.remotejobplatform.authservice.exception.ApiException;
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

    public AuthController(AuthService authService, AuthCookieService authCookieService) {
        this.authService = authService;
        this.authCookieService = authCookieService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public UserResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        LoginResult result = authService.login(request);
        authCookieService.setAuthCookies(response, result.accessToken(), result.refreshToken());
        return result.user();
    }

    @PostMapping("/refresh")
    public MessageResponse refresh(HttpServletRequest request, HttpServletResponse response) {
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

    @GetMapping("/me")
    public UserResponse me(HttpServletRequest request) {
        String accessToken = authCookieService.resolveAccessToken(request);
        if (accessToken == null) {
            throw new ApiException(401, "auth.unauthorized", "Chưa đăng nhập");
        }
        return authService.currentUser(accessToken);
    }
}
