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

    enum Purpose {
        RESET(RESET_LIFETIME),
        ACTIVATION(ACTIVATION_LIFETIME);

        private final Duration lifetime;

        Purpose(Duration lifetime) {
            this.lifetime = lifetime;
        }
    }

    record Redeemed(UUID userId, Purpose purpose) {}

    private final JdbcClient jdbc;
    private final Clock clock;

    SingleUseTokens(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    String issueVerification(UUID userId, String email) {
        jdbc.sql(
                        "UPDATE email_verification_tokens SET consumed_at = now() WHERE user_id = :userId AND consumed_at IS NULL")
                .param("userId", userId)
                .update();
        String token = SecureTokens.token();
        jdbc.sql("""
                        INSERT INTO email_verification_tokens (id, user_id, email, token_hash, expires_at)
                        VALUES (:id, :userId, :email, :hash, :expiresAt)
                        """)
                .param("id", Ids.next())
                .param("userId", userId)
                .param("email", email)
                .param("hash", Hashing.sha256(token))
                .param("expiresAt", Times.utc(clock.instant().plus(VERIFICATION_LIFETIME)))
                .update();
        return token;
    }

    Optional<UUID> redeemVerification(String token) {
        return jdbc.sql("""
                        UPDATE email_verification_tokens t SET consumed_at = now()
                        FROM users u
                        WHERE t.token_hash = :hash AND t.consumed_at IS NULL AND t.expires_at > now()
                          AND u.id = t.user_id AND u.email = t.email
                        RETURNING t.user_id
                        """)
                .param("hash", Hashing.sha256(token))
                .query(UUID.class)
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

    void cancelPasswordTokens(UUID userId) {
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
