package com.iam.audit;

import com.iam.audit.AuditEventType.Result;
import com.iam.common.security.AccessContext;
import com.iam.common.security.ActorType;
import com.iam.common.security.CurrentAccess;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A single audit record under construction. The actor defaults to whoever is making the current request. */
public final class AuditEvent {

    /** Metadata keys containing these words are refused, so a secret cannot slip into the log by accident. */
    private static final Set<String> FORBIDDEN = Set.of("password", "secret", "token", "code", "credential");

    private final AuditEventType type;
    private Result result = Result.SUCCESS;
    private UUID organizationId;
    private ActorType actorType = ActorType.ANONYMOUS;
    private UUID actorId;
    private String actorLabel;
    private String targetType;
    private String targetId;
    private String targetLabel;
    private final Map<String, Object> metadata = new LinkedHashMap<>();

    private AuditEvent(AuditEventType type) {
        this.type = type;
    }

    public static AuditEvent of(AuditEventType type) {
        AuditEvent event = new AuditEvent(type);
        CurrentAccess.find().ifPresent(event::actor);
        return event;
    }

    private void actor(AccessContext access) {
        organizationId = access.organizationId();
        actor(access.actorType(), access.actorId(), access.actorLabel());
    }

    public AuditEvent actor(ActorType type, UUID id, String label) {
        this.actorType = type;
        this.actorId = id;
        this.actorLabel = label;
        return this;
    }

    public AuditEvent user(UUID id, String email) {
        return actor(ActorType.USER, id, email);
    }

    public AuditEvent system() {
        return actor(ActorType.SYSTEM, null, null);
    }

    public AuditEvent organization(UUID id) {
        this.organizationId = id;
        return this;
    }

    public AuditEvent target(String type, Object id, String label) {
        this.targetType = type;
        this.targetId = id == null ? null : id.toString();
        this.targetLabel = label;
        return this;
    }

    public AuditEvent result(Result value) {
        this.result = value;
        return this;
    }

    public AuditEvent with(String key, Object value) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (FORBIDDEN.stream().anyMatch(lower::contains)) {
            throw new IllegalArgumentException("Audit metadata must not carry '" + key + "'");
        }
        if (value != null) {
            metadata.put(key, value);
        }
        return this;
    }

    AuditEventType type() {
        return type;
    }

    Result result() {
        return result;
    }

    UUID organizationId() {
        return organizationId;
    }

    ActorType actorType() {
        return actorType;
    }

    UUID actorId() {
        return actorId;
    }

    String actorLabel() {
        return actorLabel;
    }

    String targetType() {
        return targetType;
    }

    String targetId() {
        return targetId;
    }

    String targetLabel() {
        return targetLabel;
    }

    Map<String, Object> metadata() {
        return metadata;
    }
}
