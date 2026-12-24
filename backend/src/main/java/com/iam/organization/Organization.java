package com.iam.organization;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "organizations")
@DynamicUpdate
public class Organization extends VersionedEntity {

    public enum Status {
        ACTIVE,
        SUSPENDED
    }

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, updatable = false)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    protected Organization() {}

    Organization(String name, String slug) {
        super(Ids.next());
        this.name = name.trim();
        this.slug = slug;
    }

    void rename(String value) {
        this.name = value.trim();
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }
}
