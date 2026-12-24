package com.iam.authorization;

import java.util.Set;

/** Organization-level roles, including inherited ones, and the permissions they add up to. */
public record EffectiveAccess(Set<String> roles, Set<String> permissions) {}
