package com.iam.application;

import java.util.List;
import java.util.UUID;

/** Published inside the transaction that disables clients, so their tokens end with it. */
public record ClientsRevoked(List<UUID> clientIds, String reason) {}
