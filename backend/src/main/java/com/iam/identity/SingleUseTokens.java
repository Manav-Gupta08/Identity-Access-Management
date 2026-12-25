package com.iam.identity;

import com.iam.common.crypto.Hashing;
import com.iam.common.crypto.SecureTokens;
import com.iam.common.persistence.Ids;
import com.iam.common.persistence.Times;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Tokens sent by email. Only hashes are stored, issuing a new one cancels earlier ones, and redeeming is a single
 * atomic update, so two simultaneous clicks cannot both succeed.
 */
@Component
class SingleUseTokens {

    static final Duration VERIFICATION_LIFETIME = Duration.ofHours(24);
    static final Duration RESET_LIFETIME = Duration.ofMinutes(30);
    static final Duration ACTIVATION_LIFETIME = Duration.ofHours(72);

    private static final String REGISTRATION = "REGISTRATION";
    private static final String CHANGE = "CHANGE";

    enum Purpose {
        RESET(RESET_LIFETIME),
        ACTIVATION(ACTIVATION_LIFETIME);

        private final Duration lifetime;

        Purpose(Duration lifetime) {
            this.lifetime = lifetime;
        }
    }

    record Redeemed(UUID userId, Purpose purpose) {}

    /** @param replacesCurrent whether the account is to move to this address, or already has it */
    record ProvenEmail(UUID userId, String email, boolean replacesCurrent) {}

    private final JdbcClient jdbc;
    private final Clock clock;

    SingleUseTokens(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    String issueVerification(UUID userId, String email) {
        return issueEmailToken(userId, email, REGISTRATION);
    }

    String issueEmailChange(UUID userId, String newEmail) {
        return issueEmailToken(userId, newEmail, CHANGE);
    }

    private String issueEmailToken(UUID userId, String email, String purpose) {
        cancelEmailTokens(userId);
        String token = SecureTokens.token();
        jdbc.sql("""
                        INSERT INTO email_verification_tokens (id, user_id, email, purpose, token_hash, expires_at)
                        VALUES (:id, :userId, :email, :purpose, :hash, :expiresAt)
                        """)
                .param("id", Ids.next())
                .param("userId", userId)
                .param("email", email)
                .param("purpose", purpose)
                .param("hash", Hashing.sha256(token))
                .param("expiresAt", Times.utc(clock.instant().plus(VERIFICATION_LIFETIME)))
                .update();
        return token;
    }

    Optional<ProvenEmail> redeemEmailToken(String token) {
        return jdbc.sql("""
                        UPDATE email_verification_tokens SET consumed_at = now()
                        WHERE token_hash = :hash AND consumed_at IS NULL AND expires_at > now()
                        RETURNING user_id, email, purpose
                        """)
                .param("hash", Hashing.sha256(token))
                .query((rs, row) -> new ProvenEmail(
                        rs.getObject("user_id", UUID.class),
                        rs.getString("email"),
                        CHANGE.equals(rs.getString("purpose"))))
                .optional();
    }

    String issuePasswordToken(UUID userId, Purpose purpose) {
        cancelPasswordTokens(userId);
        String token = SecureTokens.token();
        jdbc.sql("""
                        INSERT INTO password_reset_tokens (id, user_id, purpose, token_hash, expires_at)
                        VALUES (:id, :userId, :purpose, :hash, :expiresAt)
                        """)
                .param("id", Ids.next())
                .param("userId", userId)
                .param("purpose", purpose.name())
                .param("hash", Hashing.sha256(token))
                .param("expiresAt", Times.utc(clock.instant().plus(purpose.lifetime)))
                .update();
        return token;
    }

    Optional<Redeemed> redeemPasswordToken(String token) {
        return jdbc.sql("""
                        UPDATE password_reset_tokens SET consumed_at = now()
                        WHERE token_hash = :hash AND consumed_at IS NULL AND expires_at > now()
                        RETURNING user_id, purpose
                        """)
                .param("hash", Hashing.sha256(token))
                .query((rs, row) ->
                        new Redeemed(rs.getObject("user_id", UUID.class), Purpose.valueOf(rs.getString("purpose"))))
                .optional();
    }

    /** Links sent before a credential changed may be in the wrong hands. */
    void cancelAll(UUID userId) {
        cancelPasswordTokens(userId);
        cancelEmailTokens(userId);
    }

    private void cancelEmailTokens(UUID userId) {
        jdbc.sql(
                        "UPDATE email_verification_tokens SET consumed_at = now() WHERE user_id = :userId AND consumed_at IS NULL")
                .param("userId", userId)
                .update();
    }

    private void cancelPasswordTokens(UUID userId) {
        jdbc.sql("UPDATE password_reset_tokens SET consumed_at = now() WHERE user_id = :userId AND consumed_at IS NULL")
                .param("userId", userId)
                .update();
    }

    int purge() {
        return jdbc.sql("DELETE FROM email_verification_tokens WHERE expires_at < now() - interval '7 days'")
                        .update()
                + jdbc.sql("DELETE FROM password_reset_tokens WHERE expires_at < now() - interval '7 days'")
                        .update();
    }
}
