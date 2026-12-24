package com.iam.session;

import java.util.List;
import java.util.UUID;

/** Published inside the revoking transaction so dependent grants end together with their sessions. */
public record SessionsRevoked(List<UUID> sessionIds, String reason) {}
