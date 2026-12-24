package com.iam.oauth;

import com.iam.application.ApplicationAccess;
import com.iam.application.ApplicationAccess.Circumstances;
import com.iam.application.ApplicationAccess.Facts;
import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Result;
import com.iam.audit.AuditService;
import com.iam.authorization.engine.PolicyEngine.Outcome;
import com.iam.common.tenancy.SystemTransactional;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.stereotype.Component;

/** Asks the access engine about a user and a client, and records refusals. */
@Component
class ApplicationGate {

    private final ApplicationAccess access;
    private final AuditService audit;
    private final SessionAddress addresses;
    private final Clock clock;

    ApplicationGate(ApplicationAccess access, AuditService audit, SessionAddress addresses, Clock clock) {
        this.access = access;
        this.audit = audit;
        this.addresses = addresses;
        this.clock = clock;
    }

    /** @param refusal what decided against access, or null when allowed */
    record Decision(Facts facts, String refusal) {
        boolean allowed() {
            return refusal == null;
        }
    }

    Decision decide(RegisteredClient client, GrantPrincipal user) {
        UUID organizationId = ClientMetadata.organizationId(client);
        Optional<Facts> facts = access.facts(organizationId, ClientMetadata.applicationId(client), user.userId());
        if (facts.isEmpty()) {
            return new Decision(null, "unknown_user_or_application");
        }
        // A token request comes from the client's server, so the address that matters is the user's own session's.
        Outcome outcome = access.evaluate(
                facts.get(),
                new Circumstances(
                        user.assuranceLevel(),
                        user.authMethods().stream().map(Enum::name).collect(Collectors.toSet()),
                        addresses.of(user.sessionId()),
                        clock.instant()));
        if (outcome.allowed()) {
            return new Decision(facts.get(), null);
        }
        audit.recordIndependently(AuditEvent.of(AuditEventType.APPLICATION_ACCESS_DENIED)
                .organization(organizationId)
                .user(user.userId(), facts.get().email())
                .target("APPLICATION", facts.get().applicationId(), facts.get().applicationName())
                .result(Result.DENIED)
                .with("reason", outcome.decidingPolicy()));
        return new Decision(facts.get(), outcome.decidingPolicy());
    }

    @Component
    static class SessionAddress {

        private final JdbcClient jdbc;

        SessionAddress(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @SystemTransactional(readOnly = true)
        public String of(UUID sessionId) {
            return sessionId == null
                    ? null
                    : jdbc.sql("SELECT coalesce(host(ip_address), '') FROM user_sessions WHERE id = :id")
                            .param("id", sessionId)
                            .query(String.class)
                            .optional()
                            .filter(address -> !address.isEmpty())
                            .orElse(null);
        }
    }
}
