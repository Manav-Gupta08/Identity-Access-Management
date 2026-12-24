package com.iam.insight;

import java.time.Instant;
import java.util.UUID;

/** @param reason why an attempt failed; null for successes */
record AuthenticationEventView(
        UUID id,
        Instant occurredAt,
        String type,
        String result,
        String reason,
        String method,
        UUID userId,
        String user,
        String ipAddress,
        String userAgent) {

    EventCursor cursor() {
        return new EventCursor(occurredAt, id);
    }
}
