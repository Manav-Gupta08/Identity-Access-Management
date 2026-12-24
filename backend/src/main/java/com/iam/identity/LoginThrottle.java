package com.iam.identity;

import com.iam.common.persistence.Times;
import com.iam.common.tenancy.SystemTransactional;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Counts failed logins and locks accounts. Increments are atomic, so parallel guesses are all counted. */
@Component
public class LoginThrottle {

    private static final int DEFAULT_MAX_FAILURES = 5;
    private static final int DEFAULT_LOCKOUT_MINUTES = 15;

    private final JdbcClient jdbc;

    public LoginThrottle(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param justLocked true only for the failure that crossed the threshold */
    public record Failure(int count, boolean justLocked, int lockoutMinutes) {}

    /** Applies the strictest threshold among the person's organizations. */
    @SystemTransactional
    public Failure recordFailure(UUID userId) {
        return jdbc.sql("""
                        WITH limits AS (
                            SELECT coalesce(min(p.max_failed_logins), :maxFailures) AS threshold,
                                   coalesce(max(p.lockout_minutes), :lockout) AS minutes
                            FROM organization_memberships m
                            JOIN security_policies p ON p.organization_id = m.organization_id
                            WHERE m.user_id = :userId AND m.status = 'ACTIVE'
                        ), counted AS (
                            SELECT u.id, CASE WHEN u.locked_until <= now() THEN 1 ELSE u.failed_login_count + 1 END AS failures
                            FROM users u WHERE u.id = :userId FOR UPDATE
                        )
                        UPDATE users u SET
                            failed_login_count = c.failures,
                            locked_until = CASE
                                WHEN u.locked_until > now() THEN u.locked_until
                                WHEN c.failures >= l.threshold THEN now() + make_interval(mins => l.minutes)
                            END
                        FROM counted c, limits l
                        WHERE u.id = c.id
                        RETURNING u.failed_login_count, u.failed_login_count = l.threshold AS just_locked, l.minutes
                        """)
                .param("maxFailures", DEFAULT_MAX_FAILURES)
                .param("lockout", DEFAULT_LOCKOUT_MINUTES)
                .param("userId", userId)
                .query((rs, row) -> new Failure(
                        rs.getInt("failed_login_count"), rs.getBoolean("just_locked"), rs.getInt("minutes")))
                .single();
    }

    /** @return how many failures preceded this success */
    @SystemTransactional
    public int recordSuccess(UUID userId, UUID membershipId, Instant now) {
        int failures = jdbc.sql("SELECT failed_login_count FROM users WHERE id = :userId FOR UPDATE")
                .param("userId", userId)
                .query(Integer.class)
                .single();
        jdbc.sql(
                        "UPDATE users SET failed_login_count = 0, locked_until = NULL, last_login_at = :now WHERE id = :userId")
                .param("now", Times.utc(now))
                .param("userId", userId)
                .update();
        jdbc.sql("UPDATE organization_memberships SET last_login_at = :now WHERE id = :membershipId")
                .param("now", Times.utc(now))
                .param("membershipId", membershipId)
                .update();
        return failures;
    }

    @SystemTransactional
    public void unlock(UUID userId) {
        jdbc.sql("UPDATE users SET failed_login_count = 0, locked_until = NULL WHERE id = :userId")
                .param("userId", userId)
                .update();
    }
}
