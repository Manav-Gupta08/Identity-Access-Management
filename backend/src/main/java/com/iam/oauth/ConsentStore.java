package com.iam.oauth;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.persistence.PgArrays;
import com.iam.common.tenancy.SystemTransactional;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.stereotype.Component;

/** Remembers which scopes a person has agreed to share with a client. */
@Component
class ConsentStore implements OAuth2AuthorizationConsentService {

    private final JdbcClient jdbc;
    private final ClientDirectory clients;
    private final AuditService audit;

    ConsentStore(JdbcClient jdbc, ClientDirectory clients, AuditService audit) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.audit = audit;
    }

    @Override
    @SystemTransactional
    public void save(OAuth2AuthorizationConsent consent) {
        RegisteredClient client = Objects.requireNonNull(clients.findById(consent.getRegisteredClientId()), "client");
        UUID userId = UUID.fromString(consent.getPrincipalName());
        jdbc.sql("""
                        INSERT INTO authorization_consents (client_id, user_id, organization_id, scopes)
                        VALUES (:clientId, :userId, :organizationId, :scopes)
                        ON CONFLICT (client_id, user_id) DO UPDATE SET scopes = EXCLUDED.scopes, updated_at = now()
                        """)
                .param("clientId", UUID.fromString(client.getId()))
                .param("userId", userId)
                .param("organizationId", ClientMetadata.organizationId(client))
                .param("scopes", PgArrays.of(consent.getScopes()))
                .update();
        audit.record(AuditEvent.of(AuditEventType.CONSENT_GRANTED)
                .organization(ClientMetadata.organizationId(client))
                .target("OAUTH_CLIENT", client.getId(), client.getClientName())
                .with("scopes", List.copyOf(consent.getScopes())));
    }

    @Override
    @SystemTransactional
    public void remove(OAuth2AuthorizationConsent consent) {
        jdbc.sql("DELETE FROM authorization_consents WHERE client_id = :clientId AND user_id = :userId")
                .param("clientId", UUID.fromString(consent.getRegisteredClientId()))
                .param("userId", UUID.fromString(consent.getPrincipalName()))
                .update();
    }

    @Override
    @SystemTransactional(readOnly = true)
    public OAuth2AuthorizationConsent findById(String registeredClientId, String principalName) {
        return jdbc.sql("SELECT scopes FROM authorization_consents WHERE client_id = :clientId AND user_id = :userId")
                .param("clientId", UUID.fromString(registeredClientId))
                .param("userId", UUID.fromString(principalName))
                .query((rs, n) -> {
                    OAuth2AuthorizationConsent.Builder consent =
                            OAuth2AuthorizationConsent.withId(registeredClientId, principalName);
                    PgArrays.strings(rs, "scopes").forEach(consent::scope);
                    return consent.build();
                })
                .optional()
                .orElse(null);
    }
}
