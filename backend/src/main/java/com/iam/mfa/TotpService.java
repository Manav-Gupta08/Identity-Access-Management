package com.iam.mfa;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import com.iam.common.crypto.SecretCipher;
import com.iam.common.persistence.Ids;
import com.iam.common.tenancy.SystemTransactional;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.util.encoders.Base32;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Authenticator-app codes (RFC 6238). Seeds are encrypted at rest and a code is accepted only once. */
@Component
public class TotpService {

    private static final Duration STEP = Duration.ofSeconds(30);
    /** RFC 4226 recommends seeds as long as the hash output, which is 160 bits for SHA-1. */
    private static final int SECRET_BYTES = 20;
    /** One step either side tolerates clock drift between the server and a phone. */
    private static final int DRIFT_STEPS = 1;

    private static final String ISSUER = "Identity and Access Management";

    private final TimeBasedOneTimePasswordGenerator generator = new TimeBasedOneTimePasswordGenerator(STEP);
    private final SecureRandom random = new SecureRandom();
    private final JdbcClient jdbc;
    private final SecretCipher cipher;
    private final Clock clock;

    TotpService(JdbcClient jdbc, SecretCipher cipher, Clock clock) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.clock = clock;
    }

    /** @param uri rendered as a QR code; both members are shown once and never returned again */
    public record Enrollment(String secret, String uri) {}

    private record Method(UUID id, SecretKey key) {}

    /** Starts over if an earlier enrollment was left unfinished. An active factor is not affected. */
    @SystemTransactional
    Enrollment begin(UUID userId, String email) {
        byte[] secret = new byte[SECRET_BYTES];
        random.nextBytes(secret);
        jdbc.sql("DELETE FROM mfa_methods WHERE user_id = :userId AND type = 'TOTP' AND status = 'PENDING'")
                .param("userId", userId)
                .update();
        jdbc.sql("""
                        INSERT INTO mfa_methods (id, user_id, type, label, status, secret_ciphertext)
                        VALUES (:id, :userId, 'TOTP', 'Authenticator app', 'PENDING', :secret)
                        """)
                .param("id", Ids.next())
                .param("userId", userId)
                .param("secret", cipher.encrypt(secret, context(userId)))
                .update();
        String encoded = Base32.toBase32String(secret).replace("=", "");
        return new Enrollment(
                encoded,
                "otpauth://totp/" + encode(ISSUER + ":" + email) + "?secret=" + encoded + "&issuer=" + encode(ISSUER)
                        + "&algorithm=SHA1&digits=6&period=30");
    }

    /** Authenticator apps read a plus sign literally, so spaces have to be percent-encoded. */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Completes enrollment only when the app produces a valid code, replacing any previous authenticator. */
    @SystemTransactional
    boolean activate(UUID userId, String code) {
        Method pending = find(userId, "PENDING");
        if (pending == null) {
            return false;
        }
        OptionalLong step = matchingStep(pending.key(), code);
        if (step.isEmpty()) {
            return false;
        }
        jdbc.sql("DELETE FROM mfa_methods WHERE user_id = :userId AND type = 'TOTP' AND status = 'ACTIVE'")
                .param("userId", userId)
                .update();
        jdbc.sql("""
                        UPDATE mfa_methods SET status = 'ACTIVE', activated_at = now(), last_used_at = now(), last_used_step = :step
                        WHERE id = :id
                        """).param("step", step.getAsLong()).param("id", pending.id()).update();
        return true;
    }

    /** Verifies a code and burns its time step in one atomic update, so a code seen in transit cannot be replayed. */
    @SystemTransactional
    boolean verify(UUID userId, String code) {
        Method active = find(userId, "ACTIVE");
        if (active == null) {
            return false;
        }
        OptionalLong step = matchingStep(active.key(), code);
        return step.isPresent()
                && jdbc.sql("""
                                        UPDATE mfa_methods SET last_used_step = :step, last_used_at = now()
                                        WHERE id = :id AND (last_used_step IS NULL OR last_used_step < :step)
                                        """)
                                .param("step", step.getAsLong())
                                .param("id", active.id())
                                .update()
                        == 1;
    }

    @SystemTransactional
    boolean remove(UUID userId) {
        return jdbc.sql("DELETE FROM mfa_methods WHERE user_id = :userId AND type = 'TOTP'")
                        .param("userId", userId)
                        .update()
                > 0;
    }

    /** Encrypts seeds anew that still depend on a key being replaced. */
    @SystemTransactional
    public int renewEncryption() {
        if (!cipher.isReplacingKey()) {
            return 0;
        }
        record Stored(UUID id, UUID userId, byte[] secret) {}
        return jdbc
                .sql("SELECT id, user_id, secret_ciphertext FROM mfa_methods WHERE type = 'TOTP' FOR UPDATE")
                .query((rs, n) -> new Stored(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getBytes("secret_ciphertext")))
                .list()
                .stream()
                .mapToInt(stored -> cipher.renew(stored.secret(), context(stored.userId()))
                        .map(renewed -> jdbc.sql("UPDATE mfa_methods SET secret_ciphertext = :secret WHERE id = :id")
                                .param("secret", renewed)
                                .param("id", stored.id())
                                .update())
                        .orElse(0))
                .sum();
    }

    private Method find(UUID userId, String status) {
        return jdbc.sql("""
                        SELECT id, secret_ciphertext FROM mfa_methods
                        WHERE user_id = :userId AND type = 'TOTP' AND status = :status
                        """)
                .param("userId", userId)
                .param("status", status)
                .query((rs, n) -> new Method(
                        rs.getObject("id", UUID.class),
                        new SecretKeySpec(
                                cipher.decrypt(rs.getBytes("secret_ciphertext"), context(userId)),
                                TimeBasedOneTimePasswordGenerator.TOTP_ALGORITHM_HMAC_SHA1)))
                .optional()
                .orElse(null);
    }

    private OptionalLong matchingStep(SecretKey key, String code) {
        Instant now = clock.instant();
        long current = now.getEpochSecond() / STEP.toSeconds();
        long matched = -1;
        for (int offset = -DRIFT_STEPS; offset <= DRIFT_STEPS; offset++) {
            if (constantTimeEquals(codeAt(key, now.plus(STEP.multipliedBy(offset))), code)) {
                matched = current + offset;
            }
        }
        return matched < 0 ? OptionalLong.empty() : OptionalLong.of(matched);
    }

    private String codeAt(SecretKey key, Instant instant) {
        try {
            return generator.generateOneTimePasswordString(key, instant);
        } catch (InvalidKeyException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static boolean constantTimeEquals(String left, String right) {
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }

    private static String context(UUID userId) {
        return "totp:" + userId;
    }
}
