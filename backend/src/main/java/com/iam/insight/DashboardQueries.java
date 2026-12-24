package com.iam.insight;

import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Category;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.CurrentAccess;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Figures for the dashboards, always computed from current rows. */
@Component
class DashboardQueries {

    private static final String LIVE_SESSION =
            "revoked_at IS NULL AND expires_at > now() AND last_active_at > now() - make_interval(secs => idle_timeout_seconds)";

    /** Things an administrator did, as opposed to what people do with their own accounts. */
    private static final Set<Category> ADMINISTRATION =
            Set.of(Category.ORGANIZATION, Category.IDENTITY, Category.ACCESS, Category.APPLICATION, Category.POLICY);

    private static final int RECENT = 8;

    private final JdbcClient jdbc;
    private final EventQueries events;

    DashboardQueries(JdbcClient jdbc, EventQueries events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    /** Reporting period and the width of one chart bucket, as PostgreSQL intervals. */
    enum Window {
        DAY("24 hours", "1 hour"),
        WEEK("7 days", "6 hours"),
        MONTH("30 days", "1 day");

        private final String length;
        private final String bucket;

        Window(String length, String bucket) {
            this.length = length;
            this.bucket = bucket;
        }
    }

    record Counts(
            long totalMembers,
            long activeMembers,
            long pendingInvitations,
            long applications,
            long enabledApplications,
            long activeSessions,
            long membersWithMfa) {}

    record Bucket(Instant start, long succeeded, long failed) {}

    record Share(String label, long count) {}

    record Overview(Counts counts, List<Bucket> signIns, List<AuditEventView> recentSecurityEvents) {}

    record Security(
            List<Bucket> signIns,
            List<Share> failureReasons,
            List<Share> failureSources,
            List<Share> signInMethods,
            long activeSessions,
            long lockouts,
            long lockedAccounts,
            long suspiciousEvents,
            long activeMembers,
            long membersWithMfa,
            List<AuditEventView> suspicious,
            List<AuditEventView> administrativeChanges) {}

    /** @param includeEvents false for people who may see the dashboard but not the audit log */
    @Transactional(readOnly = true)
    public Overview overview(boolean includeEvents) {
        return new Overview(
                counts(), signIns(Window.WEEK), includeEvents ? recent(Set.of(Category.SECURITY), false) : List.of());
    }

    @Transactional(readOnly = true)
    public Security security(Window window) {
        Counts counts = counts();
        record Incidents(long lockouts, long suspicious, long locked) {}
        Incidents incidents = jdbc.sql("""
                        SELECT count(*) FILTER (WHERE event_type = :lockout) AS lockouts,
                               count(*) FILTER (WHERE severity <> 'INFO' AND event_type <> :lockout) AS suspicious,
                               (SELECT count(*) FROM organization_memberships m JOIN users u ON u.id = m.user_id
                                WHERE m.organization_id = :organizationId AND u.locked_until > now()) AS locked
                        FROM audit_events
                        WHERE organization_id = :organizationId AND category = 'SECURITY'
                          AND occurred_at > now() - cast(:length AS interval)
                        """)
                .param("lockout", AuditEventType.ACCOUNT_LOCKED.name())
                .param("organizationId", organizationId())
                .param("length", window.length)
                .query(Incidents.class)
                .single();
        return new Security(
                signIns(window),
                shares("coalesce(reason, 'unknown')", "result = 'FAILURE'", window),
                shares("host(ip_address)", "result = 'FAILURE' AND ip_address IS NOT NULL", window),
                shares("method", "result = 'SUCCESS' AND event_type = 'LOGIN' AND method IS NOT NULL", window),
                counts.activeSessions(),
                incidents.lockouts(),
                incidents.locked(),
                incidents.suspicious(),
                counts.activeMembers(),
                counts.membersWithMfa(),
                recent(Set.of(Category.SECURITY), true),
                recent(ADMINISTRATION, false));
    }

    private Counts counts() {
        return jdbc.sql("""
                        SELECT m.*, a.*, s.active_sessions, i.pending_invitations
                        FROM (SELECT count(*) AS total_members,
                                     count(*) FILTER (WHERE m.status = 'ACTIVE' AND u.status = 'ACTIVE') AS active_members,
                                     count(*) FILTER (WHERE m.status = 'ACTIVE' AND u.status = 'ACTIVE' AND u.mfa_enabled)
                                         AS members_with_mfa
                              FROM organization_memberships m JOIN users u ON u.id = m.user_id
                              WHERE m.organization_id = :organizationId) m,
                             (SELECT count(*) AS applications, count(*) FILTER (WHERE status = 'ACTIVE') AS enabled_applications
                              FROM applications WHERE organization_id = :organizationId) a,
                             (SELECT count(*) AS active_sessions FROM user_sessions
                              WHERE organization_id = :organizationId AND\s""" + LIVE_SESSION + """
                             ) s,
                             (SELECT count(*) AS pending_invitations FROM invitations
                              WHERE organization_id = :organizationId AND status = 'PENDING' AND expires_at > now()) i
                        """)
                .param("organizationId", organizationId())
                .query(Counts.class)
                .single();
    }

    /** Includes empty buckets, so a quiet period shows as zero instead of being skipped. */
    private List<Bucket> signIns(Window window) {
        return jdbc.sql("""
                        WITH bounds AS (
                            SELECT cast(:bucket AS interval) AS width,
                                   date_bin(cast(:bucket AS interval), now(), timestamptz 'epoch') AS last
                        ), counted AS (
                            SELECT date_bin(b.width, e.occurred_at, timestamptz 'epoch') AS start,
                                   count(*) FILTER (WHERE e.result = 'SUCCESS' AND e.event_type = 'LOGIN') AS succeeded,
                                   count(*) FILTER (WHERE e.result = 'FAILURE') AS failed
                            FROM authentication_events e, bounds b
                            WHERE e.organization_id = :organizationId
                              AND e.occurred_at > now() - cast(:length AS interval) - b.width
                            GROUP BY 1
                        )
                        SELECT s.start, coalesce(c.succeeded, 0) AS succeeded, coalesce(c.failed, 0) AS failed
                        FROM bounds b
                        CROSS JOIN LATERAL generate_series(
                            b.last - cast(:length AS interval) + b.width, b.last, b.width) AS s(start)
                        LEFT JOIN counted c ON c.start = s.start
                        ORDER BY s.start
                        """)
                .param("bucket", window.bucket)
                .param("length", window.length)
                .param("organizationId", organizationId())
                .query((rs, n) -> new Bucket(Times.instant(rs, "start"), rs.getLong("succeeded"), rs.getLong("failed")))
                .list();
    }

    /** Both SQL fragments are constants from this class. */
    private List<Share> shares(String expression, String condition, Window window) {
        return jdbc.sql("SELECT " + expression + " AS label, count(*) AS count FROM authentication_events"
                        + " WHERE organization_id = :organizationId AND occurred_at > now() - cast(:length AS interval)"
                        + " AND " + condition + " GROUP BY 1 ORDER BY 2 DESC, 1 LIMIT 6")
                .param("organizationId", organizationId())
                .param("length", window.length)
                .query(Share.class)
                .list();
    }

    private List<AuditEventView> recent(Set<Category> categories, boolean notableOnly) {
        return events.recent(PgArrays.ofEnums(categories), notableOnly, RECENT);
    }

    private static UUID organizationId() {
        return CurrentAccess.require().organizationId();
    }
}
