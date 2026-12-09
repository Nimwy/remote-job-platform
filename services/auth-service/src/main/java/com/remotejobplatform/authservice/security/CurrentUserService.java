package com.remotejobplatform.authservice.security;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nimbusds.jwt.JWTClaimsSet;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.repository.UserRepository;
import com.remotejobplatform.authservice.service.AuthCookieService;

import jakarta.servlet.http.HttpServletRequest;

@Service
public class CurrentUserService {

    private final AuthCookieService authCookieService;
    private final JwtService jwtService;
    private final UserRepository userRepository;

    public CurrentUserService(AuthCookieService authCookieService,
                              JwtService jwtService,
                              UserRepository userRepository) {
        this.authCookieService = authCookieService;
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public User requireUser(HttpServletRequest request) {
        String accessToken = authCookieService.resolveAccessToken(request);
        if (accessToken == null) {
            throw new ApiException(401, "auth.unauthorized", "Chưa đăng nhập");
        }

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
        return user;
    }

    @Transactional(readOnly = true)
    public User requireActiveHr(HttpServletRequest request) {
        User user = requireUser(request);
        if (user.getRole() != User.Role.HR) {
            throw new ApiException(403, "auth.forbidden_hr", "Không có quyền HR");
        }
        if (user.getStatus() != User.Status.ACTIVE) {
            throw new ApiException(403, "auth.hr_not_active", "Tài khoản HR chưa được duyệt hoặc đã bị khoá");
        }
        return user;
    }

    @Transactional(readOnly = true)
    public User requireAdmin(HttpServletRequest request) {
        User user = requireUser(request);
        if (user.getRole() != User.Role.ADMIN) {
            throw new ApiException(403, "auth.forbidden_admin", "Không có quyền Admin");
        }
        if (user.getStatus() != User.Status.ACTIVE) {
            throw new ApiException(403, "auth.admin_not_active", "Tài khoản Admin không hoạt động");
        }
        return user;
    }
}
