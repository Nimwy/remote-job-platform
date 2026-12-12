package com.remotejobplatform.authservice.controller;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.remotejobplatform.authservice.client.GoogleOAuthClient;
import com.remotejobplatform.authservice.config.GoogleOAuthProperties;
import com.remotejobplatform.authservice.dto.AuthDtos.LoginResult;
import com.remotejobplatform.authservice.dto.GoogleUserInfo;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.security.OAuthStateService;
import com.remotejobplatform.authservice.service.AuthCookieService;
import com.remotejobplatform.authservice.service.AuthService;
import com.remotejobplatform.authservice.service.GoogleAuthService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/api/auth/google")
public class GoogleOAuthController {

    private final GoogleOAuthProperties properties;
    private final GoogleOAuthClient googleOAuthClient;
    private final GoogleAuthService googleAuthService;
    private final AuthService authService;
    private final AuthCookieService authCookieService;
    private final OAuthStateService oauthStateService;

    public GoogleOAuthController(GoogleOAuthProperties properties,
                                 GoogleOAuthClient googleOAuthClient,
                                 GoogleAuthService googleAuthService,
                                 AuthService authService,
                                 AuthCookieService authCookieService,
                                 OAuthStateService oauthStateService) {
        this.properties = properties;
        this.googleOAuthClient = googleOAuthClient;
        this.googleAuthService = googleAuthService;
        this.authService = authService;
        this.authCookieService = authCookieService;
        this.oauthStateService = oauthStateService;
    }

    @GetMapping("/login")
    public ResponseEntity<Void> login(HttpServletResponse response) {
        requireConfigured();

        String state = oauthStateService.issue(response);
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(googleOAuthClient.authorizationUrl(state)))
                .build();
    }

    @GetMapping("/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        requireConfigured();

        oauthStateService.validate(request, state);
        oauthStateService.clear(response);

        if (code == null || code.isBlank()) {
            throw new ApiException(400, "auth.google_missing_code", "Thiếu mã uỷ quyền từ Google");
        }

        String googleAccessToken = googleOAuthClient.exchangeCode(code);
        GoogleUserInfo info = googleOAuthClient.fetchUserInfo(googleAccessToken);
        User user = googleAuthService.resolveUser(info);

        if (user.getStatus().isBlockedLike()) {
            throw new ApiException(401, "auth.user_blocked", "Tài khoản đã bị khoá");
        }

        LoginResult session = authService.startSession(user);
        authCookieService.setAuthCookies(response, session.accessToken(), session.refreshToken());

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(properties.getFrontendUrl()))
                .build();
    }

    private void requireConfigured() {
        if (!properties.isConfigured()) {
            throw new ApiException(501, "auth.google_not_configured", "Google OAuth chưa được cấu hình");
        }
    }
}
