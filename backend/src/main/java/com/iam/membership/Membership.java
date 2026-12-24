package com.iam.membership;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A person's place in one organization. Suspending it leaves their other organizations untouched. */
@Entity
@Table(name = "organization_memberships")
@DynamicUpdate
public class Membership extends VersionedEntity {

    public enum Status {
        ACTIVE,
        /** Temporarily blocked; roles are kept. */
        SUSPENDED,
        /** Has left; the record stays for history. */
        DEACTIVATED
    }

    @Column(nullable = false, updatable = false)
    private UUID organizationId;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    private String jobTitle;
    private String department;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> attributes = Map.of();

    private boolean passwordChangeRequired;

    protected Membership() {}

    Membership(UUID organizationId, UUID userId) {
        super(Ids.next());
        this.organizationId = organizationId;
        this.userId = userId;
    }

    void describe(String title, String unit, Map<String, String> custom) {
        this.jobTitle = title;
        this.department = unit;
        this.attributes = custom == null ? Map.of() : Map.copyOf(custom);
    }

    void changeStatus(Status value) {
        this.status = value;
    }

    void requirePasswordChange() {
        this.passwordChangeRequired = true;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getUserId() {
        return userId;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isPasswordChangeRequired() {
        return passwordChangeRequired;
    }
}
