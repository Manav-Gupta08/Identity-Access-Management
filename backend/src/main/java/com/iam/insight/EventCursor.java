package com.iam.insight;

import com.iam.common.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

/** Position in a stream ordered by time and ID, newest first. Opaque to clients. */
record EventCursor(Instant occurredAt, UUID id) {

    String encode() {
        String value = ChronoUnit.MICROS.between(Instant.EPOCH, occurredAt) + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.US_ASCII));
    }

    /** @return null for a null cursor, meaning the start of the stream */
    static EventCursor decode(String cursor) {
        if (cursor == null) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII).split(":", 2);
            return new EventCursor(
                    Instant.EPOCH.plus(Long.parseLong(parts[0]), ChronoUnit.MICROS), UUID.fromString(parts[1]));
        } catch (RuntimeException ex) {
            throw ApiException.invalid("cursor", "is not valid");
        }
    }
}
