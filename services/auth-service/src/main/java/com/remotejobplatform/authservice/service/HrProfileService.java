package com.remotejobplatform.authservice.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.authservice.dto.HrProfileDtos.ContactInput;
import com.remotejobplatform.authservice.dto.HrProfileDtos.ContactItem;
import com.remotejobplatform.authservice.dto.HrProfileDtos.HrProfileResponse;
import com.remotejobplatform.authservice.dto.HrProfileDtos.HrProfileUpdateRequest;
import com.remotejobplatform.authservice.entity.User;
import com.remotejobplatform.authservice.entity.UserContact;
import com.remotejobplatform.authservice.exception.ApiException;
import com.remotejobplatform.authservice.repository.UserRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class HrProfileService {

    private static final Set<String> CONTACT_CHANNELS =
            Set.of("zalo", "telegram", "linkedin", "phone", "email");

    private final ProjectionSyncService projectionSyncService;
    private final UserRepository userRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public HrProfileService(ProjectionSyncService projectionSyncService,
                            UserRepository userRepository) {
        this.projectionSyncService = projectionSyncService;
        this.userRepository = userRepository;
    }

    private User requireWithContacts(Long userId) {
        return userRepository.findByIdWithContacts(userId)
                .orElseThrow(() -> new ApiException(
                        401, "auth.user_not_found", "Người dùng không tồn tại"));
    }

    @Transactional(readOnly = true)
    public HrProfileResponse getProfile(Long userId) {
        return toResponse(requireWithContacts(userId));
    }

    @Transactional
    public HrProfileResponse updateProfile(Long userId, HrProfileUpdateRequest request) {
        User user = requireWithContacts(userId);

        if (request == null) {
            throw new ApiException(422, "validation_error", "Request body không được để trống");
        }

        boolean changed = false;

        if (request.name() != null) {
            String name = request.name().trim();
            if (name.isEmpty() || name.length() > 100) {
                throw new ApiException(422, "validation_error", "name phải từ 1 đến 100 ký tự");
            }
            if (!name.equals(user.getName())) {
                user.setName(name);
                changed = true;
            }
        }

        if (request.companyName() != null) {
            String companyName = request.companyName().trim();
            if (companyName.length() > 150) {
                throw new ApiException(422, "validation_error", "company_name tối đa 150 ký tự");
            }
            if (!companyName.equals(user.getCompanyName())) {
                user.setCompanyName(companyName);
                changed = true;
            }
        }

        if (request.avatar() != null) {
            String avatar = request.avatar().trim();
            if (avatar.length() > 255) {
                throw new ApiException(422, "validation_error", "avatar tối đa 255 ký tự");
            }
            String normalized = avatar.isEmpty() ? null : avatar;
            if (normalized == null ? user.getAvatar() != null : !normalized.equals(user.getAvatar())) {
                user.setAvatar(normalized);
                changed = true;
            }
        }

        if (request.contacts() != null) {
            List<UserContact> normalized = normalizeContacts(user, request.contacts());
            if (shouldReplace(user.getContacts(), normalized)) {
                user.getContacts().clear();
                entityManager.flush();
                user.getContacts().addAll(normalized);
                changed = true;
            }
        }

        if (changed) {
            long version = user.nextProfileVersion();
            projectionSyncService.recordPendingAndScheduleAfterCommit(
                    user, version, user.getStatus().name());
        }

        return toResponse(user);
    }

    private List<UserContact> normalizeContacts(User user, List<ContactInput> inputs) {
        List<UserContact> contacts = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (ContactInput input : inputs) {
            if (input == null) {
                throw new ApiException(422, "validation_error", "Contact không được null");
            }

            String channel = input.channel() == null
                    ? ""
                    : input.channel().trim().toLowerCase(Locale.ROOT);
            String value = input.value() == null ? "" : input.value().trim();

            if (!CONTACT_CHANNELS.contains(channel)) {
                throw new ApiException(422, "validation_error", "Channel không hợp lệ: " + channel);
            }
            if (value.isEmpty() || value.length() > 255) {
                throw new ApiException(422, "validation_error", "Giá trị contact phải từ 1 đến 255 ký tự");
            }
            if (!seen.add(channel)) {
                throw new ApiException(422, "validation_error", "Channel bị trùng: " + channel);
            }

            contacts.add(new UserContact(user, channel, value));
        }

        return contacts;
    }

    private boolean shouldReplace(List<UserContact> existing, List<UserContact> incoming) {
        if (existing.size() != incoming.size()) {
            return true;
        }

        Set<String> existingPairs = new HashSet<>();
        for (UserContact contact : existing) {
            existingPairs.add(contact.getChannel() + "=" + contact.getValue());
        }

        for (UserContact contact : incoming) {
            if (!existingPairs.contains(contact.getChannel() + "=" + contact.getValue())) {
                return true;
            }
        }

        return false;
    }

    private HrProfileResponse toResponse(User user) {
        List<ContactItem> contacts = user.getContacts().stream()
                .sorted((left, right) -> left.getId() == null || right.getId() == null
                        ? 0
                        : left.getId().compareTo(right.getId()))
                .map(contact -> new ContactItem(contact.getChannel(), contact.getValue()))
                .toList();

        return new HrProfileResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getCompanyName(),
                user.getAvatar(),
                user.getStatus().name().toLowerCase(Locale.ROOT),
                user.getProfileVersion(),
                contacts
        );
    }
}
