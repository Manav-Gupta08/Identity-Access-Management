package com.iam.organization;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.policy.SecurityPolicyService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationService {

    private final OrganizationRepository organizations;
    private final SecurityPolicyService policies;
    private final AuditService audit;
    private final JdbcClient jdbc;

    public OrganizationService(
            OrganizationRepository organizations, SecurityPolicyService policies, AuditService audit, JdbcClient jdbc) {
        this.organizations = organizations;
        this.policies = policies;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    public record Details(
            UUID id,
            String name,
            String slug,
            String status,
            long memberCount,
            long applicationCount,
            Instant createdAt) {}

    /** Creates an organization with default policies. The caller adds the first owner in the same transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Organization create(String name, String slug) {
        if (organizations.existsBySlug(slug)) {
            throw ApiException.conflict("The address '" + slug + "' is already taken");
        }
        Organization organization = organizations.saveAndFlush(new Organization(name, slug));
        policies.createDefault(organization.getId());
        return organization;
    }

    @SystemTransactional(readOnly = true)
    public Optional<Organization> findBySlug(String slug) {
        return organizations.findBySlug(slug);
    }

    @SystemTransactional(readOnly = true)
    public Optional<Organization> findById(UUID id) {
        return organizations.findById(id);
    }

    @SystemTransactional(readOnly = true)
    public boolean anyExists() {
        return organizations.count() > 0;
    }

    @Transactional(readOnly = true)
    public Details details() {
        return jdbc.sql("""
                        SELECT o.id, o.name, o.slug, o.status, o.created_at,
                               (SELECT count(*) FROM organization_memberships m WHERE m.organization_id = o.id) AS member_count,
                               (SELECT count(*) FROM applications a WHERE a.organization_id = o.id) AS application_count
                        FROM organizations o WHERE o.id = :id
                        """)
                .param("id", CurrentAccess.require().organizationId())
                .query(Details.class)
                .single();
    }

    @Transactional
    public Details rename(String name) {
        UUID id = CurrentAccess.require().organizationId();
        Organization organization = organizations.findById(id).orElseThrow(() -> ApiException.notFound("Organization"));
        String before = organization.getName();
        organization.rename(name);
        organizations.saveAndFlush(organization);
        audit.record(AuditEvent.of(AuditEventType.ORGANIZATION_UPDATED)
                .target("ORGANIZATION", id, organization.getName())
                .with("previousName", before));
        return details();
    }
}
