package com.iam.application;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A product that relies on this service. It can have several OAuth clients, for example a web app and a batch job. */
@Entity
@Table(name = "applications")
public class Application extends VersionedEntity {

    public enum Type {
        /** Server-rendered or backed by a server that can keep a secret. */
        WEB,
        /** Runs in the browser; cannot keep a secret. */
        SPA,
        /** Installed on a device; cannot keep a secret. */
        NATIVE,
        /** Acts on its own behalf, without a user. */
        MACHINE
    }

    public enum Status {
        ACTIVE,
        DISABLED
    }

    @Column(nullable = false, updatable = false)
    private UUID organizationId;

    @Column(nullable = false)
    private String name;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    private String launchUrl;
    private String audience;
    private boolean assignmentRequired;
    private short requiredAssuranceLevel = 1;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> allowedAuthMethods = List.of();

    @Column(updatable = false)
    private UUID createdBy;

    protected Application() {}

    Application(UUID organizationId, Type type, UUID createdBy) {
        super(Ids.next());
        this.organizationId = organizationId;
        this.type = type;
        this.createdBy = createdBy;
    }

    void apply(ApplicationSettings settings) {
        this.name = settings.name().trim();
        this.description = settings.description();
        this.launchUrl = blankToNull(settings.launchUrl());
        this.audience = blankToNull(settings.audience());
        this.assignmentRequired = settings.assignmentRequired();
        this.requiredAssuranceLevel = (short) settings.requiredAssuranceLevel();
        this.allowedAuthMethods = List.copyOf(settings.allowedAuthMethods());
    }

    void changeStatus(Status value) {
        this.status = value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public String getName() {
        return name;
    }

    public Type getType() {
        return type;
    }

    public Status getStatus() {
        return status;
    }
}
