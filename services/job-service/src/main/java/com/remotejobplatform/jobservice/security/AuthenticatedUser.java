package com.remotejobplatform.jobservice.security;

import java.util.List;

public record AuthenticatedUser(
        Long userId,
        List<String> roles
) {

    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }

    public boolean isHr() {
        return hasRole("HR");
    }

    public boolean isAdmin() {
        return hasRole("ADMIN");
    }
}
