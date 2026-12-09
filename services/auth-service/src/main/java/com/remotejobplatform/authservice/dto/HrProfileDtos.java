package com.remotejobplatform.authservice.dto;

import java.util.List;

public final class HrProfileDtos {

    private HrProfileDtos() {
    }

    public record ContactItem(
            String channel,
            String value
    ) {
    }

    public record ContactInput(
            String channel,
            String value
    ) {
    }

    public record HrProfileResponse(
            Long id,
            String name,
            String email,
            String companyName,
            String status,
            long profileVersion,
            List<ContactItem> contacts
    ) {
    }

    public record HrProfileUpdateRequest(
            String name,
            String companyName,
            List<ContactInput> contacts
    ) {
    }
}
