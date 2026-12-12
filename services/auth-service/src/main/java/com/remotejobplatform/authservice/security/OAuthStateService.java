package com.remotejobplatform.authservice.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import com.remotejobplatform.authservice.exception.ApiException;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * OAuth state chống CSRF cho luồng Google.
 * State lưu trong cookie HttpOnly ngắn hạn thay vì session server-side:
 * trình duyệt gửi lại cùng cookie ở callback nên vẫn ràng buộc đúng phiên.
 */
@Service
public class OAuthStateService {

    private static final String COOKIE_NAME = "oauth_state";
    private static final String COOKIE_PATH = "/api/auth";

    private final SecureRandom secureRandom = new SecureRandom();
    private final boolean secureCookie;
    private final Duration ttl;

    public OAuthStateService(@Value("${app.auth-cookie-secure:false}") boolean secureCookie,
                             @Value("${app.oauth.google.state-ttl-seconds:300}") long ttlSeconds) {
        this.secureCookie = secureCookie;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    public String issue(HttpServletResponse response) {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, state)
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Lax")
                .path(COOKIE_PATH)
                .maxAge(ttl)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return state;
    }

    public void validate(HttpServletRequest request, String state) {
        String stored = readCookie(request);
        if (state == null || state.isBlank() || stored == null || stored.isBlank()) {
            throw new ApiException(400, "auth.google_state_invalid", "OAuth state không hợp lệ");
        }
        boolean equal = MessageDigest.isEqual(
                stored.getBytes(StandardCharsets.UTF_8),
                state.getBytes(StandardCharsets.UTF_8));
        if (!equal) {
            throw new ApiException(400, "auth.google_state_invalid", "OAuth state không hợp lệ");
        }
    }

    public void clear(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Lax")
                .path(COOKIE_PATH)
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
