package com.remotejobplatform.authservice.security;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Hai lớp bảo vệ dùng chung cho mọi request:
 *
 * 1. CSRF origin check: request thay đổi trạng thái (POST/PUT/PATCH/DELETE) có Origin/Referer
 *    phải khớp tuyệt đối origin trong allowlist. Không có header thì bỏ qua (CLI/tool nội bộ),
 *    đây là quyết định có chủ đích — trình duyệt hiện đại luôn gửi Origin cho POST cross-site.
 * 2. Security headers: chống MIME sniffing, framing, rò rỉ referrer, và HSTS khi bật.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestGuardFilter extends OncePerRequestFilter {

    private static final Set<String> UNSAFE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final Set<String> allowedOrigins;
    private final boolean hstsEnabled;

    public RequestGuardFilter(
            @Value("${app.security.allowed-origins:}") String allowedOrigins,
            @Value("${app.security.hsts-enabled:false}") boolean hstsEnabled) {
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .map(RequestGuardFilter::normalizeOrigin)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
        this.hstsEnabled = hstsEnabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        applySecurityHeaders(response);

        if (UNSAFE_METHODS.contains(request.getMethod()) && !originAllowed(request)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(
                    "{\"error\":{\"code\":\"security.csrf_origin_blocked\","
                            + "\"message\":\"Nguồn gốc request không hợp lệ\",\"details\":null}}");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /** Đặt trước filter chain để cả response lỗi (4xx/5xx) cũng có header bảo mật. */
    private void applySecurityHeaders(HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        // API chỉ trả JSON: chặn mọi tài nguyên, chặn framing/base-uri.
        response.setHeader("Content-Security-Policy",
                "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
        if (hstsEnabled) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
    }

    private boolean originAllowed(HttpServletRequest request) {
        String header = request.getHeader("Origin");
        if (header == null || header.isBlank()) {
            header = request.getHeader("Referer");
        }
        if (header == null || header.isBlank()) {
            return true;
        }

        String origin = extractOrigin(header);
        if (origin == null) {
            return false;
        }
        return allowedOrigins.contains(normalizeOrigin(origin));
    }

    /**
     * Chỉ lấy scheme://host[:port]; bỏ path, userinfo, và default port.
     */
    private static String extractOrigin(String value) {
        try {
            URI uri = URI.create(value);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            int port = uri.getPort();
            boolean defaultPort = ("http".equalsIgnoreCase(uri.getScheme()) && port == 80)
                    || ("https".equalsIgnoreCase(uri.getScheme()) && port == 443);
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String netloc = port == -1 || defaultPort ? host : host + ":" + port;
            return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + netloc;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String normalizeOrigin(String origin) {
        String normalized = origin.trim().toLowerCase(Locale.ROOT);
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
