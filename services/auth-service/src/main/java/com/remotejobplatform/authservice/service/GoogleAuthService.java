package com.remotejobplatform.authservice.service;

import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.authservice.dto.GoogleUserInfo;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.repository.UserRepository;

@Service
public class GoogleAuthService {

    private final UserRepository userRepository;

    public GoogleAuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Tìm hoặc tạo user từ Google identity.
     *
     * - Đã có google_id → dùng luôn.
     * - Email đã tồn tại và chưa liên kết Google → liên kết.
     * - Email đã liên kết google_id khác → 409, không tự ghi đè.
     * - Chưa có → tạo HR mới với status PENDING (không bypass duyệt của Admin).
     */
    @Transactional
    public User resolveUser(GoogleUserInfo info) {
        String email = info.email().trim().toLowerCase(Locale.ROOT);

        User byGoogleId = userRepository.findByGoogleId(info.subject()).orElse(null);
        if (byGoogleId != null) {
            return byGoogleId;
        }

        User byEmail = userRepository.findByEmail(email).orElse(null);
        if (byEmail != null) {
            if (byEmail.getGoogleId() != null && !byEmail.getGoogleId().equals(info.subject())) {
                throw new ApiException(409, "auth.google_link_conflict",
                        "Email đã liên kết với tài khoản Google khác");
            }
            byEmail.setGoogleId(info.subject());
            return byEmail;
        }

        String name = info.name() == null || info.name().isBlank() ? email : info.name().trim();
        User user = new User(
                User.Role.HR,
                name,
                email,
                null,
                null,
                User.Status.PENDING
        );
        user.setGoogleId(info.subject());

        try {
            return userRepository.saveAndFlush(user);
        } catch (RuntimeException ex) {
            // Hai callback đồng thời cho cùng email: đọc lại thay vì tạo trùng.
            return userRepository.findByEmail(email)
                    .orElseThrow(() -> new ApiException(
                            409, "auth.google_link_conflict", "Không thể tạo tài khoản từ Google"));
        }
    }
}
