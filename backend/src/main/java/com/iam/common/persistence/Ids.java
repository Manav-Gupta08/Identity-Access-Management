package com.iam.common.persistence;

import java.security.SecureRandom;
import java.util.UUID;

/** Creates version 7 UUIDs: unguessable enough to expose, and time-ordered so index inserts stay local. */
public final class Ids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {}

    public static UUID next() {
        long random = RANDOM.nextLong();
        long high = (System.currentTimeMillis() << 16) | 0x7000L | (random >>> 52);
        long low = (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(high, low);
    }
}
