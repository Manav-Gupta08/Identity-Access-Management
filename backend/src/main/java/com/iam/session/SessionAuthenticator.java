package com.iam.session;

import com.iam.authorization.EffectiveAccess;
import com.iam.authorization.EffectiveAccessResolver;
import com.iam.common.crypto.Hashing;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.AccessContext;
import com.iam.common.security.ActorType;
import com.iam.common.security.AuthMethod;
import com.iam.common.security.RequiredAction;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Turns a session token into an {@link AccessContext}. This is the hot path: one query, no transaction. */
@Component
public class SessionAuthenticator {

    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(1);
    private static final int MAX_TOKEN_LENGTH = 128;
    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final EffectiveAccessResolver effectiveAccess;
    private final SessionService sessions;
    private final JsonMapper json;
    private final Clock clock;

    public SessionAuthenticator(
            JdbcClient jdbc,
            EffectiveAccessResolver effectiveAccess,
            SessionService sessions,
            JsonMapper json,
            Clock clock) {
        this.jdbc = jdbc;
        this.effectiveAccess = effectiveAccess;
        this.sessions = sessions;
        this.json = json;
        this.clock = clock;
    }

    private record Row(AccessContext context, Instant lastActiveAt) {}

    public Optional<AccessContext> authenticate(String token, String ipAddress) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            return Optional.empty();
        }
        Optional<Row> row = jdbc.sql("SELECT * FROM resolve_session(:hash)")
                .param("hash", Hashing.sha256(token))
                .query((rs, n) -> map(rs))
                .optional();
        row.filter(found -> found.lastActiveAt().plus(TOUCH_INTERVAL).isBefore(clock.instant()))
                .ifPresent(found -> sessions.touch(found.context().sessionId(), ipAddress));
        return row.map(Row::context).map(this::withPermissions);
    }

    /**
     * Only after the session was read and its connection given back, because this may need a connection as well. If each
     * of many requests kept one while waiting for a second, none would ever be free.
     */
    private AccessContext withPermissions(AccessContext context) {
        EffectiveAccess access = effectiveAccess.resolve(context.membershipId(), context.authzVersion());
        return context.granting(access.roles(), access.permissions());
    }

    private Row map(ResultSet rs) throws SQLException {
        AccessContext context = new AccessContext(
                ActorType.USER,
                rs.getObject("user_id", UUID.class),
                rs.getString("email"),
                rs.getString("display_name"),
                rs.getObject("organization_id", UUID.class),
                rs.getString("organization_slug"),
                rs.getLong("authz_version"),
                rs.getObject("membership_id", UUID.class),
                rs.getObject("session_id", UUID.class),
                Set.of(),
                Set.of(),
                rs.getInt("assurance_level"),
                enums(rs, "auth_methods", AuthMethod.class),
                enums(rs, "required_actions", RequiredAction.class),
                Times.instant(rs, "authenticated_at"),
                Times.instant(rs, "reauthenticated_at"),
                Duration.ofMinutes(rs.getInt("step_up_minutes")),
                rs.getString("job_title"),
                rs.getString("department"),
                json.readValue(rs.getString("attributes"), JSON_OBJECT));
        return new Row(context, Times.instant(rs, "last_active_at"));
    }

    private static <E extends Enum<E>> Set<E> enums(ResultSet rs, String column, Class<E> type) throws SQLException {
        return PgArrays.strings(rs, column).stream()
                .map(name -> Enum.valueOf(type, name))
                .collect(Collectors.toUnmodifiableSet());
    }
}
