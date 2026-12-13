package com.remotejobplatform.authservice.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.authservice.client.JobServiceProjectionClient;
import com.remotejobplatform.authservice.dto.AdminActionResult;
import com.remotejobplatform.authservice.dto.AdminUserResponse;
import com.remotejobplatform.authservice.dto.PagedResponse;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.repository.UserRepository;

@Service
public class AdminUserService {

    private static final String PROJECTION_QUEUED = "QUEUED";

    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final ProjectionSyncService projectionSyncService;
    private final JobServiceProjectionClient jobServiceClient;

    public AdminUserService(UserRepository userRepository,
                            RefreshTokenService refreshTokenService,
                            ProjectionSyncService projectionSyncService,
                            JobServiceProjectionClient jobServiceClient) {
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.projectionSyncService = projectionSyncService;
        this.jobServiceClient = jobServiceClient;
    }

    @Transactional(readOnly = true)
    public PagedResponse<AdminUserResponse> listHrUsers(String search, String status, int page, int pageSize) {
        validatePagination(page, pageSize);
        User.Status statusFilter = parseStatus(status);
        String normalizedSearch = search == null || search.isBlank() ? null : search.trim();

        Pageable pageable = PageRequest.of(
                page - 1,
                pageSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Page<User> users = userRepository.searchUsers(
                User.Role.HR,
                normalizedSearch,
                statusFilter,
                pageable
        );

        List<Long> userIds = users.getContent().stream().map(User::getId).toList();
        Map<Long, Long> counts = jobServiceClient.fetchJobCounts(userIds);

        return PagedResponse.from(users.map(user -> toResponse(
                user,
                null,
                counts == null ? null : counts.get(user.getId())
        )));
    }

    @Transactional
    public AdminActionResult approve(Long userId) {
        User user = getHrUser(userId);
        if (user.getStatus() != User.Status.PENDING) {
            throw new ApiException(
                    400, "user.only_pending_can_approve", "Chỉ tài khoản pending mới được duyệt");
        }

        user.setStatus(User.Status.ACTIVE);
        long version = user.nextProfileVersion();
        projectionSyncService.recordPendingAndScheduleAfterCommit(user, version, "ACTIVE");

        return new AdminActionResult(toResponse(user, PROJECTION_QUEUED, jobCount(user.getId())), true);
    }

    /**
     * Khoá HR: chuyển sang BLOCKING và ghi outbox desired BLOCKED.
     * Chỉ chuyển hẳn sang BLOCKED khi Job Service ACK (xem ProjectionSyncService).
     */
    @Transactional
    public AdminActionResult block(Long userId) {
        User user = getHrUser(userId);

        if (user.getStatus() == User.Status.BLOCKED || user.getStatus() == User.Status.BLOCKING) {
            return new AdminActionResult(toResponse(user, PROJECTION_QUEUED, jobCount(user.getId())), true);
        }
        if (user.getStatus() != User.Status.ACTIVE && user.getStatus() != User.Status.UNBLOCKING) {
            throw new ApiException(400, "user.cannot_block", "Không thể khoá tài khoản ở trạng thái hiện tại");
        }

        user.setStatus(User.Status.BLOCKING);
        refreshTokenService.deleteForUser(user.getId());

        long version = user.nextProfileVersion();
        projectionSyncService.recordPendingAndScheduleAfterCommit(user, version, "BLOCKED");

        return new AdminActionResult(toResponse(user, PROJECTION_QUEUED, jobCount(user.getId())), true);
    }

    /**
     * Mở khoá HR: chuyển sang UNBLOCKING và ghi outbox desired ACTIVE.
     * Chỉ chuyển hẳn sang ACTIVE khi Job Service ACK, tránh public lại quá sớm.
     */
    @Transactional
    public AdminActionResult unblock(Long userId) {
        User user = getHrUser(userId);

        if (user.getStatus() == User.Status.ACTIVE) {
            return new AdminActionResult(toResponse(user, null, jobCount(user.getId())), false);
        }
        if (user.getStatus() != User.Status.BLOCKED && user.getStatus() != User.Status.BLOCKING) {
            throw new ApiException(400, "user.only_blocked_can_unblock", "Chỉ tài khoản blocked mới được mở khoá");
        }

        user.setStatus(User.Status.UNBLOCKING);
        long version = user.nextProfileVersion();
        projectionSyncService.recordPendingAndScheduleAfterCommit(user, version, "ACTIVE");

        return new AdminActionResult(toResponse(user, PROJECTION_QUEUED, jobCount(user.getId())), true);
    }

    private User getHrUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(
                        404, "user.hr_not_found", "Không tìm thấy tài khoản HR"));
        if (user.getRole() != User.Role.HR) {
            throw new ApiException(404, "user.hr_not_found", "Không tìm thấy tài khoản HR");
        }
        return user;
    }

    private User.Status parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return User.Status.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(422, "validation_error", "status không hợp lệ");
        }
    }

    private void validatePagination(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ApiException(422, "validation_error", "page/page_size không hợp lệ");
        }
    }

    private Long jobCount(Long userId) {
        Map<Long, Long> counts = jobServiceClient.fetchJobCounts(List.of(userId));
        return counts == null ? null : counts.getOrDefault(userId, 0L);
    }

    private AdminUserResponse toResponse(User user, String projectionSync, Long jobCount) {
        return new AdminUserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getCompanyName(),
                user.getStatus().name().toLowerCase(Locale.ROOT),
                jobCount,
                user.getProfileVersion(),
                projectionSync,
                user.getCreatedAt()
        );
    }
}
