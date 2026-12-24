package com.iam.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ApplicationView(
        UUID id,
        String name,
        String description,
        String type,
        String status,
        String launchUrl,
        String audience,
        boolean assignmentRequired,
        int requiredAssuranceLevel,
        List<String> allowedAuthMethods,
        long clientCount,
        long assignedMemberCount,
        Instant createdAt,
        Instant updatedAt,
        long version) {}
