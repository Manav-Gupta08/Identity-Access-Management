package com.iam.session;

import com.iam.common.crypto.Hashing;
import com.iam.common.crypto.SecureTokens;
import com.iam.common.persistence.Ids;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.SearchPattern;
import com.iam.common.persistence.Times;
import com.iam.common.security.AuthMethod;
import com.iam.common.security.RequiredAction;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.common.web.PageRequest;
import com.iam.common.web.PageResponse;
import com.iam.common.web.RequestMetadata;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, upgrades and ends sessions. The browser holds a random token; the database holds only its hash, so a
 * leaked table cannot be turned back into live sessions.
 */
@Service
public class SessionService {

    private static final String LIVE =
            "s.revoked_at IS NULL AND s.expires_at > now() AND s.last_active_at > now() - make_interval(secs => s.idle_timeout_seconds)";

    private static final String VIEW = """
            SELECT s.id, s.user_id, u.email, u.display_name, s.organization_id, o.name AS organization_name,
                   s.assurance_level, s.auth_methods, host(s.ip_address) AS ip_address, s.browser, s.operating_system,
                   s.user_agent, s.created_at, s.last_active_at, s.expires_at
            FROM user_sessions s
            JOIN users u ON u.id = s.user_id
            JOIN organizations o ON o.id = s.organization_id
            """;

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public SessionService(JdbcClient jdbc, ApplicationEventPublisher events, Clock clock) {
        this.jdbc = jdbc;
        this.events = events;
        this.clock = clock;
    }

    @SystemTransactional
    public IssuedSession create(SessionDraft draft) {
        RequestMetadata request = RequestMetadata.current();
        Instant now = clock.instant();
        UUID id = Ids.next();
        String token = SecureTokens.token();
        Instant expiresAt = now.plus(draft.lifetime());
        jdbc.sql("""
                        INSERT INTO user_sessions (id, user_id, organization_id, membership_id, token_hash,
                            assurance_level, auth_methods, required_actions, authenticated_at, reauthenticated_at,
                            last_active_at, idle_timeout_seconds, expires_at, ip_address, user_agent, browser,
                            operating_system)
                        VALUES (:id, :userId, :organizationId, :membershipId, :tokenHash, :assurance, :methods,
                            :actions, :now, :now, :now, :idle, :expiresAt, cast(:ip AS inet), :userAgent, :browser,
                            :system)
                        """)
                .param("id", id)
                .param("userId", draft.userId())
                .param("organizationId", draft.organizationId())
                .param("membershipId", draft.membershipId())
                .param("tokenHash", Hashing.sha256(token))
                .param("assurance", draft.assuranceLevel())
                .param("methods", PgArrays.ofEnums(draft.authMethods()))
                .param("actions", PgArrays.ofEnums(draft.requiredActions()))
                .param("now", Times.utc(now))
                .param("idle", draft.idleTimeout().toSeconds())
                .param("expiresAt", Times.utc(expiresAt))
                .param("ip", request.ipAddress())
                .param("userAgent", request.userAgent())
                .param("browser", UserAgentParser.browser(request.userAgent()))
                .param("system", UserAgentParser.operatingSystem(request.userAgent()))
                .update();
        return new IssuedSession(id, token, expiresAt);
    }

    /**
     * Records a fresh proof of identity and replaces the token, so a token captured before the upgrade never gains
     * the higher privilege.
     */
    @SystemTransactional
    public IssuedSession elevate(UUID sessionId, Set<AuthMethod> proven) {
        String token = SecureTokens.token();
        return jdbc.sql("""
                        UPDATE user_sessions SET
                            token_hash = :tokenHash,
                            reauthenticated_at = :now,
                            last_active_at = :now,
                            assurance_level = greatest(assurance_level, :assurance),
                            auth_methods = ARRAY(SELECT DISTINCT unnest(auth_methods || :methods))
                        WHERE id = :id AND revoked_at IS NULL
                        RETURNING expires_at
                        """)
                .param("tokenHash", Hashing.sha256(token))
                .param("now", Times.utc(clock.instant()))
                .param("assurance", SessionDraft.assuranceOf(proven))
                .param("methods", PgArrays.ofEnums(proven))
                .param("id", sessionId)
                .query((rs, row) -> new IssuedSession(sessionId, token, Times.instant(rs, "expires_at")))
                .single();
    }

    @SystemTransactional
    public void completeAction(UUID sessionId, RequiredAction action) {
        jdbc.sql("UPDATE user_sessions SET required_actions = array_remove(required_actions, :action) WHERE id = :id")
                .param("action", action.name())
                .param("id", sessionId)
                .update();
    }

    /** Called at most once a minute per session, which is precise enough for idle timeouts. */
    @SystemTransactional
    public void touch(UUID sessionId, String ipAddress) {
        jdbc.sql("""
                        UPDATE user_sessions SET last_active_at = :now, ip_address = cast(:ip AS inet)
                        WHERE id = :id AND revoked_at IS NULL
                        """)
                .param("now", Times.utc(clock.instant()))
                .param("ip", ipAddress)
                .param("id", sessionId)
                .update();
    }

    @Transactional(readOnly = true)
    public List<SessionView> listForUser(UUID userId, UUID currentSessionId) {
        return jdbc.sql(VIEW + " WHERE s.user_id = :userId AND " + LIVE + " ORDER BY s.last_active_at DESC")
                .param("userId", userId)
                .query((rs, row) -> view(rs, currentSessionId))
                .list();
    }

    @Transactional(readOnly = true)
    public List<SessionView> listForMember(UUID organizationId, UUID userId, UUID currentSessionId) {
        return jdbc.sql(VIEW + " WHERE s.organization_id = :organizationId AND s.user_id = :userId AND " + LIVE
                        + " ORDER BY s.last_active_at DESC")
                .param("organizationId", organizationId)
                .param("userId", userId)
                .query((rs, row) -> view(rs, currentSessionId))
                .list();
    }

    @Transactional(readOnly = true)
    public PageResponse<SessionView> listForOrganization(
            UUID organizationId, String search, PageRequest page, UUID currentSessionId) {
        String where = " WHERE s.organization_id = :organizationId AND " + LIVE
                + " AND (cast(:search AS text) IS NULL OR u.email ILIKE :search OR u.display_name ILIKE :search"
                + " OR host(s.ip_address) ILIKE :search)";
        String pattern = SearchPattern.containing(search);
        List<SessionView> items = jdbc.sql(
                        VIEW + where + " ORDER BY s.last_active_at DESC, s.id LIMIT :limit OFFSET :offset")
                .param("organizationId", organizationId)
                .param("search", pattern)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query((rs, row) -> view(rs, currentSessionId))
                .list();
        long total = jdbc.sql("SELECT count(*) FROM user_sessions s JOIN users u ON u.id = s.user_id" + where)
                .param("organizationId", organizationId)
                .param("search", pattern)
                .query(Long.class)
                .single();
        return PageResponse.of(items, page, total);
    }

    /** @return whether a live session belonging to that user was ended */
    @Transactional
    public boolean revokeOwn(UUID userId, UUID sessionId, RevocationReason reason) {
        return !revoke("id = :target AND user_id = :userId", reason, userId, sessionId, null, userId)
                .isEmpty();
    }

    /** @return the affected user, or null when the organization has no such live session */
    @Transactional
    public UUID revokeInOrganization(UUID organizationId, UUID sessionId, UUID actorId) {
        List<Revoked> revoked = revoke(
                "id = :target AND organization_id = :organizationId",
                RevocationReason.REVOKED_BY_ADMIN,
                actorId,
                sessionId,
                organizationId,
                null);
        return revoked.isEmpty() ? null : revoked.getFirst().userId();
    }

    /** Ends every session of a user in one organization. */
    @SystemTransactional
    public int revokeMember(UUID organizationId, UUID userId, RevocationReason reason, UUID actorId) {
        return revoke(
                        "organization_id = :organizationId AND user_id = :userId",
                        reason,
                        actorId,
                        null,
                        organizationId,
                        userId)
                .size();
    }

    /** Ends every session of a user everywhere, optionally sparing one. */
    @SystemTransactional
    public int revokeUser(UUID userId, UUID exceptSessionId, RevocationReason reason, UUID actorId) {
        return revoke(
                        "user_id = :userId AND (cast(:target AS uuid) IS NULL OR id <> :target)",
                        reason,
                        actorId,
                        exceptSessionId,
                        null,
                        userId)
                .size();
    }

    @SystemTransactional
    public int purgeExpired() {
        return jdbc.sql("DELETE FROM user_sessions WHERE expires_at < now() - interval '30 days'")
                .update();
    }

    private record Revoked(UUID sessionId, UUID userId) {}

    private List<Revoked> revoke(
            String condition, RevocationReason reason, UUID actorId, UUID target, UUID organizationId, UUID userId) {
        List<Revoked> revoked = jdbc.sql("UPDATE user_sessions SET revoked_at = :now, revoked_reason = :reason,"
                        + " revoked_by = :actorId WHERE revoked_at IS NULL AND " + condition
                        + " RETURNING id, user_id")
                .param("now", Times.utc(clock.instant()))
                .param("reason", reason.name())
                .param("actorId", actorId)
                .param("target", target)
                .param("organizationId", organizationId)
                .param("userId", userId)
                .query((rs, row) -> new Revoked(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class)))
                .list();
        if (!revoked.isEmpty()) {
            events.publishEvent(
                    new SessionsRevoked(revoked.stream().map(Revoked::sessionId).toList(), reason.name()));
        }
        return revoked;
    }

    private static SessionView view(ResultSet rs, UUID currentSessionId) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        return new SessionView(
                id,
                rs.getObject("user_id", UUID.class),
                rs.getString("email"),
                rs.getString("display_name"),
                rs.getObject("organization_id", UUID.class),
                rs.getString("organization_name"),
                id.equals(currentSessionId),
                rs.getInt("assurance_level"),
                PgArrays.strings(rs, "auth_methods"),
                rs.getString("ip_address"),
                rs.getString("browser"),
                rs.getString("operating_system"),
                rs.getString("user_agent"),
                Times.instant(rs, "created_at"),
                Times.instant(rs, "last_active_at"),
                Times.instant(rs, "expires_at"));
    }
}
