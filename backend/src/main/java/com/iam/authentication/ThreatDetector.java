package com.iam.authentication;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Result;
import com.iam.audit.AuditService;
import com.iam.common.crypto.Hashing;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.common.web.RequestMetadata;
import com.iam.identity.UserAccount;
import com.iam.notification.Notifications;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Raises events for sign-in patterns worth a closer look. It reports; throttling and lockout do the blocking. */
@Component
class ThreatDetector {

    private static final Logger log = LoggerFactory.getLogger(ThreatDetector.class);
    private static final Duration WINDOW = Duration.ofMinutes(10);
    /** Failures against this many different accounts from one address look like a leaked password list. */
    private static final long STUFFING_ACCOUNTS = 10;

    private static final int NOTABLE_FAILURES = 3;

    private final StringRedisTemplate redis;
    private final AuditService audit;
    private final Notifications notifications;
    private final JdbcClient jdbc;

    ThreatDetector(StringRedisTemplate redis, AuditService audit, Notifications notifications, JdbcClient jdbc) {
        this.redis = redis;
        this.audit = audit;
        this.notifications = notifications;
        this.jdbc = jdbc;
    }

    /** @param organizationId where to report, or null when the attempt names no known organization */
    void loginFailed(String email, UUID organizationId) {
        String ip = RequestMetadata.current().ipAddress();
        if (ip == null) {
            return;
        }
        try {
            String key = "idx:stuffing:" + digest(ip);
            // A HyperLogLog counts distinct accounts in constant space, however large the attack.
            Long changed = redis.opsForHyperLogLog().add(key, digest(email));
            redis.expire(key, WINDOW);
            if (changed != null
                    && changed > 0
                    && redis.opsForHyperLogLog().size(key) >= STUFFING_ACCOUNTS
                    && Boolean.TRUE.equals(
                            redis.opsForValue().setIfAbsent(key + ":reported:" + organizationId, "1", WINDOW))) {
                audit.recordIndependently(AuditEvent.of(AuditEventType.CREDENTIAL_STUFFING_SUSPECTED)
                        .organization(organizationId)
                        .result(Result.FAILURE)
                        .with("windowMinutes", WINDOW.toMinutes())
                        .with("accountsTargeted", redis.opsForHyperLogLog().size(key)));
            }
        } catch (DataAccessException ex) {
            log.warn("Could not evaluate sign-in patterns", ex);
        }
    }

    /** Runs after a successful sign-in, once its session exists. */
    @SystemTransactional
    public void loginSucceeded(UserAccount account, UUID organizationId, UUID sessionId, int precedingFailures) {
        if (precedingFailures >= NOTABLE_FAILURES) {
            audit.record(event(AuditEventType.LOGIN_AFTER_FAILURES, account, organizationId)
                    .with("failures", precedingFailures));
        }
        String ip = RequestMetadata.current().ipAddress();
        boolean unfamiliar = ip != null
                && jdbc.sql("""
                                SELECT count(*) > 0 AND count(*) FILTER (WHERE ip_address = cast(:ip AS inet)) = 0
                                FROM user_sessions WHERE user_id = :userId AND id <> :sessionId
                                """)
                        .param("ip", ip)
                        .param("userId", account.getId())
                        .param("sessionId", sessionId)
                        .query(Boolean.class)
                        .single();
        if (unfamiliar) {
            audit.record(event(AuditEventType.NEW_SIGN_IN_LOCATION, account, organizationId));
            notifications.newSignIn(account.getEmail(), account.getDisplayName());
        }
    }

    private static AuditEvent event(AuditEventType type, UserAccount account, UUID organizationId) {
        return AuditEvent.of(type)
                .organization(organizationId)
                .user(account.getId(), account.getEmail())
                .target("USER", account.getId(), account.getEmail());
    }

    private static String digest(String value) {
        return HexFormat.of().formatHex(Hashing.sha256(value), 0, 16);
    }
}
