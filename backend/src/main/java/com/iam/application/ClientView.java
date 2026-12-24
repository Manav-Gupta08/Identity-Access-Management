package com.iam.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An OAuth client without its secret; only the last characters are kept to tell secrets apart. */
public record ClientView(
        UUID id,
        String clientId,
        String name,
        String type,
        String authMethod,
        String secretHint,
        Instant secretRotatedAt,
        List<String> grantTypes,
        List<String> scopes,
        List<String> redirectUris,
        List<String> postLogoutRedirectUris,
        boolean requireConsent,
        int accessTokenTtlSeconds,
        int refreshTokenTtlSeconds,
        String status,
        Instant lastUsedAt,
        Instant createdAt,
        long version) {}
