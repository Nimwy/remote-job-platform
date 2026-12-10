package com.remotejobplatform.jobservice.security;

import org.springframework.stereotype.Component;

import com.remotejobplatform.jobservice.exception.ApiException;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

@Component
public class CurrentUserResolver {

    private static final String ACCESS_COOKIE = "access_token";

    private final JwtVerifier jwtVerifier;

    public CurrentUserResolver(JwtVerifier jwtVerifier) {
        this.jwtVerifier = jwtVerifier;
    }

    public AuthenticatedUser requireHr(HttpServletRequest request) {
        AuthenticatedUser user = requireUser(request);
        if (!user.isHr()) {
            throw new ApiException(403, "auth.forbidden_hr", "Không có quyền HR");
        }
        return user;
    }

    public AuthenticatedUser requireAdmin(HttpServletRequest request) {
        AuthenticatedUser user = requireUser(request);
        if (!user.isAdmin()) {
            throw new ApiException(403, "auth.forbidden_admin", "Không có quyền Admin");
        }
        return user;
    }

    public AuthenticatedUser requireUser(HttpServletRequest request) {
        String token = resolveAccessToken(request);
        if (token == null) {
            throw new ApiException(401, "auth.unauthorized", "Chưa đăng nhập");
        }
        return jwtVerifier.verify(token);
    }

    private String resolveAccessToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }

        for (Cookie cookie : cookies) {
            if (ACCESS_COOKIE.equals(cookie.getName())
                    && cookie.getValue() != null
                    && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
