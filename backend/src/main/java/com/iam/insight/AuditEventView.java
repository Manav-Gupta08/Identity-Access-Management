package com.iam.insight;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

record AuditEventView(
        UUID id,
        Instant occurredAt,
        String category,
        String type,
        String result,
        String severity,
        String actorType,
        UUID actorId,
        String actor,
        String targetType,
        String targetId,
        String target,
        String ipAddress,
        String userAgent,
        String correlationId,
        Map<String, Object> metadata) {

    EventCursor cursor() {
        return new EventCursor(occurredAt, id);
    }
}
