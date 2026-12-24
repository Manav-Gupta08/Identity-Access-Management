package com.iam.application;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.AuthorizationVersion;
import com.iam.common.error.ApiException;
import com.iam.common.persistence.Ids;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ApplicationService {

    private static final String TARGET = "APPLICATION";

    private final ApplicationRepository applications;
    private final OAuthClientRepository clients;
    private final AuthorizationVersion version;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final JdbcClient jdbc;

    ApplicationService(
            ApplicationRepository applications,
            OAuthClientRepository clients,
            AuthorizationVersion version,
            AuditService audit,
            ApplicationEventPublisher events,
            JdbcClient jdbc) {
        this.applications = applications;
        this.clients = clients;
        this.version = version;
        this.audit = audit;
        this.events = events;
        this.jdbc = jdbc;
    }

    @Transactional
    public UUID register(Application.Type type, ApplicationSettings settings) {
        AccessContext access = CurrentAccess.require();
        Application application =
                new Application(access.organizationId(), type, access.isUser() ? access.actorId() : null);
        requireUniqueName(settings.name(), access.organizationId(), application.getId());
        application.apply(settings);
        applications.saveAndFlush(application);
        audit.record(AuditEvent.of(AuditEventType.APPLICATION_REGISTERED)
                .target(TARGET, application.getId(), application.getName())
                .with("type", type.name()));
        return application.getId();
    }

    @Transactional
    public void update(UUID id, ApplicationSettings settings, long expectedVersion) {
        Application application = require(id);
        if (application.getVersion() != expectedVersion) {
            throw new ObjectOptimisticLockingFailureException(Application.class, id);
        }
        requireUniqueName(settings.name(), CurrentAccess.require().organizationId(), id);
        application.apply(settings);
        applications.saveAndFlush(application);
        audit.record(AuditEvent.of(AuditEventType.APPLICATION_UPDATED).target(TARGET, id, application.getName()));
    }

    /** Disabling stops new sign-ins and ends every token already issued. */
    @Transactional
    public void changeStatus(UUID id, Application.Status status) {
        Application application = require(id);
        if (application.getStatus() == status) {
            return;
        }
        application.changeStatus(status);
        applications.saveAndFlush(application);
        if (status == Application.Status.DISABLED) {
            revokeTokens(id, "APPLICATION_DISABLED");
        }
        audit.record(AuditEvent.of(
                        status == Application.Status.ACTIVE
                                ? AuditEventType.APPLICATION_ENABLED
                                : AuditEventType.APPLICATION_DISABLED)
                .target(TARGET, id, application.getName()));
    }

    /** Deletes the application with its clients, tokens, consents, roles and permissions. Audit history stays. */
    @Transactional
    public void delete(UUID id) {
        Application application = require(id);
        applications.delete(application);
        applications.flush();
        version.bump(CurrentAccess.require().organizationId());
        audit.record(AuditEvent.of(AuditEventType.APPLICATION_DELETED).target(TARGET, id, application.getName()));
    }

    /** Defines a permission that means something to the application itself; this service only passes it on in tokens. */
    @Transactional
    public void definePermission(UUID applicationId, String key, String description) {
        Application application = require(applicationId);
        UUID organizationId = CurrentAccess.require().organizationId();
        boolean reserved = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM permissions WHERE key = :key
                                       AND (application_id IS NULL OR application_id = :applicationId))
                        """)
                .param("key", key)
                .param("applicationId", applicationId)
                .query(Boolean.class)
                .single();
        if (reserved) {
            throw ApiException.conflict("The permission '" + key + "' already exists");
        }
        jdbc.sql("""
                        INSERT INTO permissions (id, organization_id, application_id, key, description, category)
                        VALUES (:id, :organizationId, :applicationId, :key, :description, 'Application')
                        """)
                .param("id", Ids.next())
                .param("organizationId", organizationId)
                .param("applicationId", applicationId)
                .param("key", key)
                .param("description", description)
                .update();
        audit.record(AuditEvent.of(AuditEventType.PERMISSION_CREATED)
                .target(TARGET, applicationId, application.getName())
                .with("permission", key));
    }

    @Transactional
    public void removePermission(UUID applicationId, String key) {
        Application application = require(applicationId);
        int removed = jdbc.sql("DELETE FROM permissions WHERE application_id = :applicationId AND key = :key")
                .param("applicationId", applicationId)
                .param("key", key)
                .update();
        if (removed == 0) {
            throw ApiException.notFound("Permission");
        }
        version.bump(CurrentAccess.require().organizationId());
        audit.record(AuditEvent.of(AuditEventType.PERMISSION_DELETED)
                .target(TARGET, applicationId, application.getName())
                .with("permission", key));
    }

    Application require(UUID id) {
        return applications
                .findByIdAndOrganizationId(id, CurrentAccess.require().organizationId())
                .orElseThrow(() -> ApiException.notFound("Application"));
    }

    private void revokeTokens(UUID applicationId, String reason) {
        List<UUID> clientIds = clients.findByApplicationId(applicationId).stream()
                .map(OAuthClient::getId)
                .toList();
        if (!clientIds.isEmpty()) {
            events.publishEvent(new ClientsRevoked(clientIds, reason));
        }
    }

    private void requireUniqueName(String name, UUID organizationId, UUID id) {
        if (applications.existsByOrganizationIdAndNameIgnoreCaseAndIdNot(organizationId, name.trim(), id)) {
            throw ApiException.conflict("An application with this name already exists");
        }
    }
}
