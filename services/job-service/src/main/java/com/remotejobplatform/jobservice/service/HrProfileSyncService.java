package com.remotejobplatform.jobservice.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.dto.HrContactSnapshot;
import com.remotejobplatform.jobservice.dto.HrProfileSyncRequest;
import com.remotejobplatform.jobservice.dto.HrProfileSyncResponse;
import com.remotejobplatform.jobservice.entity.AccountStatus;
import com.remotejobplatform.jobservice.entity.HrProfile;
import com.remotejobplatform.jobservice.entity.HrProfileContact;
import com.remotejobplatform.jobservice.exception.ApiException;
import com.remotejobplatform.jobservice.exception.InvalidRequestException;
import com.remotejobplatform.jobservice.repository.HrProfileRepository;

import io.micrometer.core.instrument.MeterRegistry;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class HrProfileSyncService {

    private static final Set<String> CONTACT_CHANNELS =
            Set.of("zalo", "telegram", "linkedin", "phone", "email");

    private final HrProfileRepository hrProfileRepository;
    private final MeterRegistry meterRegistry;

    @PersistenceContext
    private EntityManager entityManager;

    public HrProfileSyncService(HrProfileRepository hrProfileRepository, MeterRegistry meterRegistry) {
        this.hrProfileRepository = hrProfileRepository;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public HrProfileSyncResponse sync(Long hrUserId, HrProfileSyncRequest request) {
        validateHrUserId(hrUserId);
        validateRequest(request);

        long profileVersion = request.profileVersion();
        String companyName = request.companyName().trim();
        AccountStatus accountStatus = parseAccountStatus(request.accountStatus());
        List<HrContactSnapshot> contacts = normalizeContacts(request.contacts());

        HrProfile profile = hrProfileRepository.findByIdForUpdate(hrUserId).orElse(null);

        if (profile == null) {
            profile = new HrProfile(hrUserId, companyName, accountStatus, profileVersion, Instant.now());
            for (HrContactSnapshot contact : contacts) {
                profile.getContacts().add(new HrProfileContact(profile, contact.channel(), contact.value()));
            }
            try {
                hrProfileRepository.saveAndFlush(profile);
            } catch (DataIntegrityViolationException ex) {
                throw new ApiException(409, "projection.concurrent_update", "Đồng bộ đồng thời, vui lòng thử lại");
            }
            meterRegistry.counter("job.projection.sync", "result", "APPLIED").increment();
            return new HrProfileSyncResponse(hrUserId, profileVersion, "APPLIED");
        }

        long currentVersion = profile.getProfileVersion();
        if (profileVersion < currentVersion) {
            throw new ApiException(409, "projection.stale_version", "Phiên bản projection đã cũ");
        }
        if (profileVersion == currentVersion) {
            if (samePayload(profile, companyName, accountStatus, contacts)) {
                meterRegistry.counter("job.projection.sync", "result", "NO_OP").increment();
                return new HrProfileSyncResponse(hrUserId, currentVersion, "NO_OP");
            }
            throw new ApiException(409, "projection.version_conflict", "Cùng version nhưng payload khác");
        }

        apply(profile, profileVersion, companyName, accountStatus, contacts);
        meterRegistry.counter("job.projection.sync", "result", "APPLIED").increment();
        return new HrProfileSyncResponse(hrUserId, profileVersion, "APPLIED");
    }

    private void apply(HrProfile profile, long profileVersion, String companyName,
                       AccountStatus accountStatus, List<HrContactSnapshot> contacts) {
        profile.setCompanyName(companyName);
        profile.setAccountStatus(accountStatus);
        profile.setProfileVersion(profileVersion);
        profile.setSyncedAt(Instant.now());

        profile.getContacts().clear();
        entityManager.flush();

        for (HrContactSnapshot contact : contacts) {
            profile.getContacts().add(new HrProfileContact(profile, contact.channel(), contact.value()));
        }
    }

    private boolean samePayload(HrProfile profile, String companyName,
                                AccountStatus accountStatus, List<HrContactSnapshot> contacts) {
        if (!profile.getCompanyName().equals(companyName)) {
            return false;
        }
        if (profile.getAccountStatus() != accountStatus) {
            return false;
        }

        Map<String, String> current = profile.getContacts().stream()
                .collect(Collectors.toMap(HrProfileContact::getChannel, HrProfileContact::getValue));
        Map<String, String> incoming = contacts.stream()
                .collect(Collectors.toMap(HrContactSnapshot::channel, HrContactSnapshot::value));
        return current.equals(incoming);
    }

    private List<HrContactSnapshot> normalizeContacts(List<HrContactSnapshot> contacts) {
        if (contacts == null) {
            return List.of();
        }

        List<HrContactSnapshot> normalized = new ArrayList<>();
        Set<String> seenChannels = new HashSet<>();

        for (HrContactSnapshot contact : contacts) {
            if (contact == null) {
                throw new InvalidRequestException("contacts", "Contact không được null");
            }

            String channel = contact.channel() == null
                    ? ""
                    : contact.channel().trim().toLowerCase(Locale.ROOT);
            String value = contact.value() == null ? "" : contact.value().trim();

            if (!CONTACT_CHANNELS.contains(channel)) {
                throw new InvalidRequestException("contacts", "Channel không hợp lệ: " + channel);
            }
            if (value.isBlank()) {
                throw new InvalidRequestException("contacts", "Giá trị contact không được để trống");
            }
            if (!seenChannels.add(channel)) {
                throw new InvalidRequestException("contacts", "Channel bị trùng: " + channel);
            }

            normalized.add(new HrContactSnapshot(channel, value));
        }

        return normalized;
    }

    private AccountStatus parseAccountStatus(String value) {
        try {
            return AccountStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new InvalidRequestException("account_status", "Giá trị không hợp lệ");
        }
    }

    private void validateRequest(HrProfileSyncRequest request) {
        if (request == null) {
            throw new InvalidRequestException("body", "Request body không được để trống");
        }
        if (request.profileVersion() == null || request.profileVersion() < 1) {
            throw new InvalidRequestException("profile_version", "Phải >= 1");
        }
        if (request.companyName() == null || request.companyName().isBlank()) {
            throw new InvalidRequestException("company_name", "Không được để trống");
        }
        if (request.accountStatus() == null || request.accountStatus().isBlank()) {
            throw new InvalidRequestException("account_status", "Không được để trống");
        }
    }

    private void validateHrUserId(Long hrUserId) {
        if (hrUserId == null || hrUserId <= 0) {
            throw new InvalidRequestException("hr_user_id", "Phải > 0");
        }
    }
}
