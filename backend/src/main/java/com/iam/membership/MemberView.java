package com.iam.membership;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A member as administrators see them. */
public record MemberView(
        UUID id,
        String email,
        String displayName,
        /** The membership status, or PENDING while the account was never activated. */
        String status,
        boolean locked,
        boolean mfaEnabled,
        String jobTitle,
        String department,
        Map<String, String> attributes,
        List<RoleRef> roles,
        Instant lastLoginAt,
        Instant createdAt) {

    public record RoleRef(UUID id, String key, String name, UUID applicationId, String applicationName) {}
}
