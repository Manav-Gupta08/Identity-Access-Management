package com.iam.authorization.role;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/** A named set of permissions. Built-in roles have no organization and cannot be changed. */
@Entity
@Table(name = "roles")
public class Role extends VersionedEntity {

    @Column(updatable = false)
    private UUID organizationId;

    @Column(updatable = false)
    private UUID applicationId;

    private UUID parentRoleId;

    @Column(updatable = false, nullable = false)
    private String key;

    @Column(nullable = false)
    private String name;

    private String description;

    protected Role() {}

    Role(UUID organizationId, UUID applicationId, String key, String name, String description, UUID parentRoleId) {
        super(Ids.next());
        this.organizationId = organizationId;
        this.applicationId = applicationId;
        this.key = key;
        update(name, description, parentRoleId);
    }

    final void update(String name, String description, UUID parentRoleId) {
        this.name = name.trim();
        this.description = description;
        this.parentRoleId = parentRoleId;
    }

    public boolean isBuiltIn() {
        return organizationId == null;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public UUID getParentRoleId() {
        return parentRoleId;
    }

    public String getKey() {
        return key;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }
}
