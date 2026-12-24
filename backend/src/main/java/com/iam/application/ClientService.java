package com.iam.application;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.AuthorizationService;
import com.iam.common.crypto.SecureTokens;
import com.iam.common.error.ApiException;
import com.iam.common.persistence.PgArrays;
import com.iam.common.security.CurrentAccess;
import com.iam.policy.SecurityPolicyService;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages OAuth clients. A secret leaves this class once, at the moment it is generated. */
@Service
class ClientService {

    private static final String TARGET = "OAUTH_CLIENT";
    private static final int HINT_LENGTH = 4;
    private static final int CLIENT_ID_LENGTH = 24;

    private final OAuthClientRepository clients;
    private final ApplicationService applications;
    private final SecurityPolicyService policies;
    private final AuthorizationService authorization;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final JdbcClient jdbc;
    private final ClientSecrets secrets = new ClientSecrets();
    private final Clock clock;

    ClientService(
            OAuthClientRepository clients,
            ApplicationService applications,
            SecurityPolicyService policies,
            AuthorizationService authorization,
            AuditService audit,
            ApplicationEventPublisher events,
            JdbcClient jdbc,
            Clock clock) {
        this.clients = clients;
        this.applications = applications;
        this.policies = policies;
        this.authorization = authorization;
        this.audit = audit;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** @param secret null for public clients */
    record Issued(UUID id, String clientId, String secret) {

        @Override
        public String toString() {
            return "Issued[clientId=" + clientId + "]";
        }
    }

    @Transactional
    public Issued create(UUID applicationId, ClientSettings settings) {
        Application application = applications.require(applicationId);
        check(application, settings);
        UUID organizationId = CurrentAccess.require().organizationId();
        OAuthClient client = new OAuthClient(
                application,
                organizationId,
                SecureTokens.readable(CLIENT_ID_LENGTH).toLowerCase(Locale.ROOT));
        client.apply(settings);
        String secret = client.getType() == OAuthClient.Type.CONFIDENTIAL ? assignSecret(client) : null;
        clients.saveAndFlush(client);
        audit.record(AuditEvent.of(AuditEventType.CLIENT_CREATED)
                .target(TARGET, client.getId(), client.getClientId())
                .with("application", application.getName())
                .with("scopes", client.getScopes()));
        return new Issued(client.getId(), client.getClientId(), secret);
    }

    /** Narrowing scopes or redirects should take effect now, so an update also ends existing tokens. */
    @Transactional
    public void update(UUID applicationId, UUID id, ClientSettings settings, long expectedVersion) {
        Application application = applications.require(applicationId);
        OAuthClient client = require(applicationId, id);
        if (client.getVersion() != expectedVersion) {
            throw new ObjectOptimisticLockingFailureException(OAuthClient.class, id);
        }
        check(application, settings);
        Set<String> removedScopes = new HashSet<>(client.getScopes());
        settings.scopes().forEach(removedScopes::remove);
        client.apply(settings);
        clients.saveAndFlush(client);
        if (!removedScopes.isEmpty()) {
            events.publishEvent(new ClientsRevoked(List.of(id), "SCOPES_REDUCED"));
        }
        audit.record(AuditEvent.of(AuditEventType.CLIENT_UPDATED)
                .target(TARGET, id, client.getClientId())
                .with("removedScopes", new TreeSet<>(removedScopes)));
    }

    /** Replaces the secret at once; the old one stops working with this transaction. */
    @Transactional
    public Issued rotateSecret(UUID applicationId, UUID id) {
        OAuthClient client = require(applicationId, id);
        if (client.getType() == OAuthClient.Type.PUBLIC) {
            throw ApiException.conflict("Public clients have no secret");
        }
        String secret = assignSecret(client);
        clients.saveAndFlush(client);
        audit.record(AuditEvent.of(AuditEventType.CLIENT_SECRET_ROTATED).target(TARGET, id, client.getClientId()));
        return new Issued(id, client.getClientId(), secret);
    }

    @Transactional
    public void revoke(UUID applicationId, UUID id) {
        OAuthClient client = require(applicationId, id);
        client.revoke();
        clients.saveAndFlush(client);
        events.publishEvent(new ClientsRevoked(List.of(id), "CLIENT_REVOKED"));
        audit.record(AuditEvent.of(AuditEventType.CLIENT_REVOKED).target(TARGET, id, client.getClientId()));
    }

    private OAuthClient require(UUID applicationId, UUID id) {
        OAuthClient client = clients.findByIdAndApplicationIdAndOrganizationId(
                        id, applicationId, CurrentAccess.require().organizationId())
                .orElseThrow(() -> ApiException.notFound("Client"));
        if (client.isRevoked()) {
            throw ApiException.conflict("This client has been revoked");
        }
        return client;
    }

    private String assignSecret(OAuthClient client) {
        String secret = SecureTokens.token();
        client.changeSecret(secrets.encode(secret), secret.substring(secret.length() - HINT_LENGTH), clock.instant());
        return secret;
    }

    private void check(Application application, ClientSettings settings) {
        boolean machine = application.getType() == Application.Type.MACHINE;
        boolean isPublic =
                application.getType() == Application.Type.SPA || application.getType() == Application.Type.NATIVE;
        if (isPublic != "none".equals(settings.authMethod())) {
            throw ApiException.invalid(
                    "authMethod", isPublic ? "must be none for this application type" : "must use a client secret");
        }
        if (machine
                && !(settings.redirectUris().isEmpty()
                        && settings.postLogoutRedirectUris().isEmpty())) {
            throw ApiException.invalid("redirectUris", "do not apply to machine-to-machine applications");
        }
        if (!machine && settings.redirectUris().isEmpty()) {
            throw ApiException.invalid("redirectUris", "needs at least one address");
        }
        RedirectUris.check("redirectUris", settings.redirectUris(), application.getType());
        RedirectUris.check("postLogoutRedirectUris", settings.postLogoutRedirectUris(), application.getType());
        checkScopes(application, settings.scopes(), machine);
    }

    /**
     * User-facing clients may request identity scopes the organization allows. Machine clients may also be given
     * platform permissions, but never one the person configuring them lacks. Both may use the application's own.
     */
    private void checkScopes(Application application, List<String> scopes, boolean machine) {
        Set<String> unknown = new HashSet<>(scopes);
        unknown.removeAll(jdbc.sql("SELECT key FROM permissions WHERE application_id = :id")
                .param("id", application.getId())
                .query(String.class)
                .list());
        if (machine) {
            List<String> platform = jdbc.sql(
                            "SELECT key FROM permissions WHERE application_id IS NULL AND key = ANY (:scopes)")
                    .param("scopes", PgArrays.of(scopes))
                    .query(String.class)
                    .list();
            authorization.requireGrantable(platform);
            platform.forEach(unknown::remove);
        } else {
            unknown.removeAll(
                    policies.get(CurrentAccess.require().organizationId()).getAllowedScopes());
        }
        if (!unknown.isEmpty()) {
            throw ApiException.invalid("scopes", "not available here: " + String.join(", ", new TreeSet<>(unknown)));
        }
    }
}
