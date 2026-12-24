package com.iam.oauth;

import com.iam.application.ApplicationAccess;
import com.iam.application.ApplicationAccess.Circumstances;
import com.iam.application.ApplicationAccess.Facts;
import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.RequestMetadata;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What a person sees about the applications they can use and what they have shared with them. */
@Service
class ConnectedApplications {

    private final ApplicationAccess access;
    private final GrantRevocation revocation;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    ConnectedApplications(
            ApplicationAccess access, GrantRevocation revocation, AuditService audit, JdbcClient jdbc, Clock clock) {
        this.access = access;
        this.revocation = revocation;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * @param accessible whether the person could open it right now
     * @param stepUpNeeded whether only a stronger sign-in is missing
     */
    record ConnectedApplication(
            UUID id,
            String name,
            String description,
            String launchUrl,
            boolean accessible,
            boolean stepUpNeeded,
            Set<String> roles,
            List<String> sharedScopes,
            Instant connectedAt) {}

    private record Consent(UUID applicationId, List<String> scopes, Instant grantedAt) {}

    @Transactional(readOnly = true)
    public List<ConnectedApplication> list() {
        AccessContext user = CurrentAccess.requireUser();
        Map<UUID, Consent> consents = jdbc
                .sql("""
                        SELECT c.application_id, x.scopes, x.granted_at
                        FROM authorization_consents x JOIN oauth_clients c ON c.id = x.client_id
                        WHERE x.user_id = :userId AND x.organization_id = :organizationId
                        """)
                .param("userId", user.actorId())
                .param("organizationId", user.organizationId())
                .query((rs, n) -> new Consent(
                        rs.getObject("application_id", UUID.class),
                        PgArrays.strings(rs, "scopes"),
                        Times.instant(rs, "granted_at")))
                .stream()
                .collect(Collectors.toMap(Consent::applicationId, consent -> consent, (first, second) -> first));
        Circumstances circumstances = new Circumstances(
                user.assuranceLevel(),
                user.authMethods().stream().map(Enum::name).collect(Collectors.toSet()),
                RequestMetadata.current().ipAddress(),
                clock.instant());
        return access.factsForAll(user.organizationId(), user.actorId()).stream()
                .map(facts -> view(facts, access.evaluate(facts, circumstances).decidingPolicy(), consents))
                .filter(view -> view.accessible() || view.stepUpNeeded() || view.connectedAt() != null)
                .toList();
    }

    private static ConnectedApplication view(Facts facts, String refusal, Map<UUID, Consent> consents) {
        Consent consent = consents.get(facts.applicationId());
        return new ConnectedApplication(
                facts.applicationId(),
                facts.applicationName(),
                facts.applicationDescription(),
                facts.launchUrl(),
                refusal == null,
                "assurance_level".equals(refusal),
                facts.applicationRoles(),
                consent == null ? List.of() : consent.scopes(),
                consent == null ? null : consent.grantedAt());
    }

    /** Withdraws consent and ends the tokens issued under it. */
    @Transactional
    public void disconnect(UUID applicationId) {
        AccessContext user = CurrentAccess.requireUser();
        List<UUID> clientIds = jdbc.sql("""
                        DELETE FROM authorization_consents x USING oauth_clients c
                        WHERE c.id = x.client_id AND c.application_id = :applicationId AND x.user_id = :userId
                        RETURNING x.client_id
                        """)
                .param("applicationId", applicationId)
                .param("userId", user.actorId())
                .query(UUID.class)
                .list();
        if (clientIds.isEmpty()) {
            throw ApiException.notFound("Connected application");
        }
        revocation.revokeForUser(user.actorId(), clientIds, "CONSENT_REVOKED");
        audit.record(AuditEvent.of(AuditEventType.CONSENT_REVOKED).target("APPLICATION", applicationId, null));
    }

    record ConsentRequest(
            String applicationName,
            String description,
            String organizationName,
            List<String> scopes,
            List<String> approved) {}

    /** Describes a pending consent for the consent screen. */
    @Transactional(readOnly = true)
    public ConsentRequest describe(String clientId, List<String> requested) {
        AccessContext user = CurrentAccess.requireUser();
        return jdbc.sql("""
                        SELECT a.name, a.description, o.name AS organization_name, c.scopes,
                               coalesce(x.scopes, '{}') AS approved
                        FROM oauth_clients c
                        JOIN applications a ON a.id = c.application_id AND a.status = 'ACTIVE'
                        JOIN organizations o ON o.id = c.organization_id
                        LEFT JOIN authorization_consents x ON x.client_id = c.id AND x.user_id = :userId
                        WHERE c.client_id = :clientId AND c.status = 'ACTIVE'
                        """)
                .param("clientId", clientId)
                .param("userId", user.actorId())
                .query((rs, n) -> {
                    List<String> allowed = PgArrays.strings(rs, "scopes");
                    return new ConsentRequest(
                            rs.getString("name"),
                            rs.getString("description"),
                            rs.getString("organization_name"),
                            requested.stream().filter(allowed::contains).toList(),
                            PgArrays.strings(rs, "approved"));
                })
                .optional()
                .orElseThrow(() -> ApiException.notFound("Application"));
    }
}
