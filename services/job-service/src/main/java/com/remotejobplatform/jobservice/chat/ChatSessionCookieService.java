package com.remotejobplatform.jobservice.chat;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Cookie phiên chat anonymous: chỉ lưu conversation UUID (HttpOnly, session cookie).
 * Đóng hẳn trình duyệt thì cookie mất; hội thoại cũ vẫn nằm trong DB cho Admin.
 */
@Component
public class ChatSessionCookieService {

    public static final String COOKIE_NAME = "rjp_chat_session";
    private static final int MAX_COOKIE_VALUE_LENGTH = 64;

    private final boolean secure;

    public ChatSessionCookieService(@Value("${app.chat.cookie-secure:false}") boolean secure) {
        this.secure = secure;
    }

    public UUID readConversationId(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (!COOKIE_NAME.equals(cookie.getName())) {
                continue;
            }
            String value = cookie.getValue();
            if (value == null || value.isBlank() || value.length() > MAX_COOKIE_VALUE_LENGTH) {
                return null;
            }
            try {
                return UUID.fromString(value.trim());
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        return null;
    }

    public void writeConversationCookie(HttpServletResponse response, UUID conversationId) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, conversationId.toString())
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
