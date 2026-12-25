package com.iam.insight;

import com.iam.common.persistence.SearchPattern;
import com.iam.common.persistence.Times;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.CursorPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Reads the event streams of the current organization. */
@Component
class EventQueries {

    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

    private static final String AUDIT = """
            SELECT e.id, e.occurred_at, e.category, e.event_type, e.result, e.severity, e.actor_type, e.actor_id,
                   e.actor_label, e.target_type, e.target_id, e.target_label, host(e.ip_address) AS ip_address,
                   e.user_agent, e.correlation_id, e.metadata::text AS metadata
            FROM audit_events e
            """;

    private static final String AUTHENTICATION = """
            SELECT e.id, e.occurred_at, e.event_type, e.result, e.reason, e.method, e.user_id, u.email,
                   host(e.ip_address) AS ip_address, e.user_agent
            FROM authentication_events e LEFT JOIN users u ON u.id = e.user_id
            """;

    private static final String NEWEST_FIRST = " ORDER BY e.occurred_at DESC, e.id DESC LIMIT :limit";

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate streaming;
    private final JsonMapper json;

    EventQueries(JdbcClient jdbc, NamedParameterJdbcTemplate template, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        // A cursor-based fetch keeps exports at constant memory. It needs its own template because the size is shared.
        this.streaming =
                new NamedParameterJdbcTemplate(template.getJdbcTemplate().getDataSource());
        this.streaming.getJdbcTemplate().setFetchSize(500);
    }

    /** Collects conditions and their parameters; only the ones in use reach the planner. */
    private static final class Conditions {

        private final List<String> clauses = new ArrayList<>(List.of("e.organization_id = :organizationId"));
        private final Map<String, Object> parameters = new HashMap<>();

        Conditions() {
            parameters.put("organizationId", CurrentAccess.require().organizationId());
        }

        Conditions when(String name, Object value, String clause) {
            if (value != null) {
                clauses.add(clause);
                parameters.put(name, value instanceof Enum<?> constant ? constant.name() : value);
            }
            return this;
        }

        Conditions after(EventCursor cursor) {
            if (cursor != null) {
                clauses.add("(e.occurred_at, e.id) < (:cursorTime, :cursorId)");
                parameters.put("cursorTime", Times.utc(cursor.occurredAt()));
                parameters.put("cursorId", cursor.id());
            }
            return this;
        }

        Conditions limit(int limit) {
            parameters.put("limit", limit);
            return this;
        }

        String where() {
            return " WHERE " + String.join(" AND ", clauses);
        }
    }

    private static Conditions conditions(EventFilter filter) {
        return new Conditions()
                .when("from", Times.utc(filter.from()), "e.occurred_at >= :from")
                .when("to", Times.utc(filter.to()), "e.occurred_at < :to")
                .when("category", filter.category(), "e.category = :category")
                .when("type", filter.type(), "e.event_type = :type")
                .when("result", filter.result(), "e.result = :result")
                .when("severity", filter.severity(), "e.severity = :severity")
                .when("actorId", filter.actorId(), "e.actor_id = :actorId")
                .when(
                        "search",
                        SearchPattern.containing(filter.search()),
                        "(e.actor_label ILIKE :search OR e.target_label ILIKE :search OR host(e.ip_address) LIKE :search"
                                + " OR e.correlation_id ILIKE :search)");
    }

    @Transactional(readOnly = true)
    public CursorPage<AuditEventView> audit(EventFilter filter, EventCursor after, int limit) {
        Conditions conditions = conditions(filter).after(after).limit(limit + 1);
        return CursorPage.of(
                jdbc.sql(AUDIT + conditions.where() + NEWEST_FIRST)
                        .params(conditions.parameters)
                        .query(auditRow())
                        .list(),
                limit,
                event -> event.cursor().encode());
    }

    /** Feeds matching events to the consumer one by one. */
    @Transactional(readOnly = true)
    public void export(EventFilter filter, int limit, Consumer<AuditEventView> consumer) {
        Conditions conditions = conditions(filter).limit(limit);
        RowMapper<AuditEventView> mapper = auditRow();
        streaming.query(AUDIT + conditions.where() + NEWEST_FIRST, conditions.parameters, (RowCallbackHandler)
                rs -> consumer.accept(mapper.mapRow(rs, 0)));
    }

    @Transactional(readOnly = true)
    public CursorPage<AuthenticationEventView> authentication(
            Instant from, Instant to, String result, UUID userId, String search, EventCursor after, int limit) {
        Conditions conditions = new Conditions()
                .when("from", Times.utc(from), "e.occurred_at >= :from")
                .when("to", Times.utc(to), "e.occurred_at < :to")
                .when("result", result, "e.result = :result")
                .when("userId", userId, "e.user_id = :userId")
                .when(
                        "search",
                        SearchPattern.containing(search),
                        "(u.email ILIKE :search OR host(e.ip_address) LIKE :search)")
                .after(after)
                .limit(limit + 1);
        return CursorPage.of(
                jdbc.sql(AUTHENTICATION + conditions.where() + NEWEST_FIRST)
                        .params(conditions.parameters)
                        .query((rs, n) -> authenticationRow(rs))
                        .list(),
                limit,
                event -> event.cursor().encode());
    }

    /** Changes made by a person or to them. */
    @Transactional(readOnly = true)
    public CursorPage<AuditEventView> involving(UUID userId, EventCursor after, int limit) {
        Conditions conditions = new Conditions()
                .when("userId", userId, "(e.actor_id = :userId OR e.target_id = cast(:userId AS text))")
                .after(after)
                .limit(limit + 1);
        return CursorPage.of(
                jdbc.sql(AUDIT + conditions.where() + NEWEST_FIRST)
                        .params(conditions.parameters)
                        .query(auditRow())
                        .list(),
                limit,
                event -> event.cursor().encode());
    }

    /** Takes the newest of each category from the index and merges them, instead of sorting everything that matches. */
    @Transactional(readOnly = true)
    public List<AuditEventView> recent(String[] categories, boolean notableOnly, int limit) {
        Conditions conditions = new Conditions()
                .when("categories", categories, "e.category = wanted.category")
                .when("quiet", notableOnly ? "INFO" : null, "e.severity <> :quiet")
                .limit(limit);
        return jdbc.sql("SELECT e.* FROM unnest(:categories) AS wanted(category) CROSS JOIN LATERAL (" + AUDIT
                        + conditions.where() + NEWEST_FIRST + ") e" + NEWEST_FIRST)
                .params(conditions.parameters)
                .query(auditRow())
                .list();
    }

    private RowMapper<AuditEventView> auditRow() {
        return (rs, n) -> new AuditEventView(
                rs.getObject("id", UUID.class),
                Times.instant(rs, "occurred_at"),
                rs.getString("category"),
                rs.getString("event_type"),
                rs.getString("result"),
                rs.getString("severity"),
                rs.getString("actor_type"),
                rs.getObject("actor_id", UUID.class),
                rs.getString("actor_label"),
                rs.getString("target_type"),
                rs.getString("target_id"),
                rs.getString("target_label"),
                rs.getString("ip_address"),
                rs.getString("user_agent"),
                rs.getString("correlation_id"),
                json.readValue(rs.getString("metadata"), JSON_OBJECT));
    }

    private static AuthenticationEventView authenticationRow(ResultSet rs) throws SQLException {
        return new AuthenticationEventView(
                rs.getObject("id", UUID.class),
                Times.instant(rs, "occurred_at"),
                rs.getString("event_type"),
                rs.getString("result"),
                rs.getString("reason"),
                rs.getString("method"),
                rs.getObject("user_id", UUID.class),
                rs.getString("email"),
                rs.getString("ip_address"),
                rs.getString("user_agent"));
    }
}
