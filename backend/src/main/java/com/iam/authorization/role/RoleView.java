package com.iam.authorization.role;

import java.util.List;
import java.util.UUID;

public record RoleView(
        UUID id,
        String key,
        String name,
        String description,
        boolean builtIn,
        UUID applicationId,
        String applicationName,
        UUID parentRoleId,
        String parentRoleName,
        List<String> permissions,
        List<String> inheritedPermissions,
        long memberCount,
        long version) {}
