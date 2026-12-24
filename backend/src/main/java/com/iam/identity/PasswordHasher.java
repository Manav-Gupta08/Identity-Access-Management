package com.iam.identity;

import java.util.concurrent.Semaphore;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Argon2id with the OWASP baseline of 19 MiB, two passes and one lane. Each hash is deliberately expensive, so the
 * number running at once is capped: a flood of logins queues here instead of exhausting memory.
 */
@Component
public class PasswordHasher {

    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;
    private static final int LANES = 1;
    private static final int MEMORY_KIB = 19 * 1024;
    private static final int PASSES = 2;

    private final Argon2PasswordEncoder encoder =
            new Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, LANES, MEMORY_KIB, PASSES);
    private final Semaphore permits =
            new Semaphore(Math.max(2, Runtime.getRuntime().availableProcessors()));
    private final String decoy = encoder.encode("decoy");

    public String hash(String password) {
        permits.acquireUninterruptibly();
        try {
            return encoder.encode(password);
        } finally {
            permits.release();
        }
    }

    /** Without a stored hash this does the same work against a decoy, so timing does not reveal unknown accounts. */
    public boolean matches(String password, String storedHash) {
        permits.acquireUninterruptibly();
        try {
            boolean matched = encoder.matches(password, storedHash == null ? decoy : storedHash);
            return matched && storedHash != null;
        } finally {
            permits.release();
        }
    }

    public boolean needsRehash(String storedHash) {
        return encoder.upgradeEncoding(storedHash);
    }
}
