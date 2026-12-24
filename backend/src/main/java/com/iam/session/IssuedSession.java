package com.iam.session;

import java.time.Instant;
import java.util.UUID;

/** @param token goes into the user's cookie and is never stored */
public record IssuedSession(UUID id, String token, Instant expiresAt) {

    @Override
    public String toString() {
        return "IssuedSession[id=" + id + "]";
    }
}
