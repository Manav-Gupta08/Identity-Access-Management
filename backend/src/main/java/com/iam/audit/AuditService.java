package com.iam.audit;

import com.iam.common.persistence.Ids;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.common.web.RequestMetadata;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Appends audit events. The database role behind this service can insert and read events but never change them. */
@Service
public class AuditService {

    private static final String INSERT = """
            INSERT INTO audit_events (id, organization_id, category, event_type, result, severity, actor_type, actor_id,
                actor_label, target_type, target_id, target_label, ip_address, user_agent, correlation_id, metadata)
            VALUES (:id, :organizationId, :category, :type, :result, :severity, :actorType, :actorId, :actorLabel,
                :targetType, :targetId, :targetLabel, cast(:ip AS inet), :userAgent, :correlationId,
                cast(:metadata AS jsonb))
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public AuditService(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Records a change inside the caller's transaction: either both are saved or neither is. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEvent event) {
        insert(event);
    }

    /** Records an event on its own. Not for use inside a transaction, which would hold a second connection. */
    @SystemTransactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(AuditEvent event) {
        insert(event);
    }

    private void insert(AuditEvent event) {
        RequestMetadata request = RequestMetadata.current();
        jdbc.sql(INSERT)
                .param("id", Ids.next())
                .param("organizationId", event.organizationId())
                .param("category", event.type().category().name())
                .param("type", event.type().name())
                .param("result", event.result().name())
                .param("severity", event.type().severity().name())
                .param("actorType", event.actorType().name())
                .param("actorId", event.actorId())
                .param("actorLabel", event.actorLabel())
                .param("targetType", event.targetType())
                .param("targetId", event.targetId())
                .param("targetLabel", event.targetLabel())
                .param("ip", request.ipAddress())
                .param("userAgent", request.userAgent())
                .param("correlationId", request.correlationId())
                .param("metadata", json.writeValueAsString(event.metadata()))
                .update();
    }
}
