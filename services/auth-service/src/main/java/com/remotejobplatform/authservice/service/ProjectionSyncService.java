package com.remotejobplatform.authservice.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.remotejobplatform.authservice.client.JobServiceProjectionClient;
import com.remotejobplatform.authservice.entity.ProjectionOutbox;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.entity.UserContact;
import com.remotejobplatform.authservice.repository.ProjectionOutboxRepository;
import com.remotejobplatform.authservice.repository.UserRepository;

@Service
public class ProjectionSyncService {

    private static final Logger log = LoggerFactory.getLogger(ProjectionSyncService.class);
    private static final Duration BASE_BACKOFF = Duration.ofSeconds(15);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(10);

    private final ProjectionOutboxRepository outboxRepository;
    private final UserRepository userRepository;
    private final JobServiceProjectionClient projectionClient;
    private final TransactionTemplate requiresNewTransaction;

    public ProjectionSyncService(ProjectionOutboxRepository outboxRepository,
                                 UserRepository userRepository,
                                 JobServiceProjectionClient projectionClient,
                                 PlatformTransactionManager transactionManager) {
        this.outboxRepository = outboxRepository;
        this.userRepository = userRepository;
        this.projectionClient = projectionClient;

        this.requiresNewTransaction = new TransactionTemplate(transactionManager);
        this.requiresNewTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Ghi outbox trong transaction của caller, rồi thử sync sau khi transaction commit.
     * Nhờ vậy trạng thái user và outbox luôn nhất quán; HTTP call không nằm trong transaction DB.
     */
    @Transactional
    public void recordPendingAndScheduleAfterCommit(User user, long profileVersion, String accountStatus) {
        Instant now = Instant.now();
        ProjectionOutbox outbox = outboxRepository.findByUserId(user.getId())
                .orElseGet(() -> new ProjectionOutbox(
                        user.getId(), profileVersion, user.getCompanyName(), accountStatus, now));

        outbox.replaceSnapshot(profileVersion, user.getCompanyName(), accountStatus, now);
        outboxRepository.save(outbox);

        Long userId = user.getId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    attemptInNewTransaction(userId);
                }
            });
        }
    }

    public void attemptInNewTransaction(Long userId) {
        try {
            requiresNewTransaction.executeWithoutResult(status -> syncPendingInternal(userId));
        } catch (RuntimeException ex) {
            log.warn("Projection sync attempt crashed for user_id={}: {}", userId, ex.getMessage());
        }
    }

    public int retryDue() {
        List<Long> userIds = outboxRepository
                .findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(
                        ProjectionOutbox.Status.PENDING, Instant.now())
                .stream()
                .map(ProjectionOutbox::getUserId)
                .toList();

        for (Long userId : userIds) {
            attemptInNewTransaction(userId);
        }
        return userIds.size();
    }

    private void syncPendingInternal(Long userId) {
        ProjectionOutbox outbox = outboxRepository.findByUserId(userId).orElse(null);
        if (outbox == null || outbox.getStatus() == ProjectionOutbox.Status.DONE) {
            return;
        }

        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            outbox.markFailed("user not found", Instant.now().plus(MAX_BACKOFF));
            outboxRepository.save(outbox);
            return;
        }

        if (!projectionClient.isConfigured()) {
            outbox.markFailed("internal token not configured", Instant.now().plus(MAX_BACKOFF));
            outboxRepository.save(outbox);
            return;
        }

        boolean synced = projectionClient.syncProfile(
                outbox.getUserId(),
                outbox.getProfileVersion(),
                outbox.getCompanyName(),
                outbox.getAccountStatus(),
                contactSnapshot(user)
        );

        if (synced) {
            outbox.markDone();
            applyAck(user, outbox.getAccountStatus());
        } else {
            outbox.markFailed("sync failed", Instant.now().plus(backoff(outbox.getAttempts())));
        }
        outboxRepository.save(outbox);
    }

    /**
     * ACK từ Job Service: kết thúc trạng thái chuyển tiếp.
     * BLOCKING -> BLOCKED, UNBLOCKING -> ACTIVE.
     * Không tăng profile_version vì payload projection không đổi.
     */
    private void applyAck(User user, String accountStatus) {
        if ("BLOCKED".equals(accountStatus) && user.getStatus() == User.Status.BLOCKING) {
            user.setStatus(User.Status.BLOCKED);
        } else if ("ACTIVE".equals(accountStatus) && user.getStatus() == User.Status.UNBLOCKING) {
            user.setStatus(User.Status.ACTIVE);
        }
    }

    /**
     * Snapshot contacts lấy tại thời điểm sync. Mỗi lần contacts đổi đều tăng profile_version
     * và ghi outbox với version mới, nên dữ liệu đọc ở đây luôn tương ứng version đang chờ.
     */
    private List<Map<String, String>> contactSnapshot(User user) {
        return user.getContacts().stream()
                .sorted(Comparator.comparing(UserContact::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(this::toContactMap)
                .toList();
    }

    private Map<String, String> toContactMap(UserContact contact) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("channel", contact.getChannel());
        map.put("value", contact.getValue());
        return map;
    }

    private Duration backoff(int attempts) {
        long multiplier = 1L << Math.min(attempts, 6);
        Duration delay = BASE_BACKOFF.multipliedBy(multiplier);
        return delay.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : delay;
    }
}
