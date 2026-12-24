package com.iam.audit;

import com.iam.common.persistence.Ids;
import com.iam.common.security.AuthMethod;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.common.web.RequestMetadata;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;

/** Records sign-in activity. Every write commits on its own, so failed attempts are kept as well. */
@Service
public class AuthenticationEventService {

    private final JdbcClient jdbc;

    public AuthenticationEventService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @SystemTransactional(propagation = Propagation.REQUIRES_NEW)
    public void succeeded(
            AuthenticationEventType type, UUID organizationId, UUID userId, UUID sessionId, AuthMethod method) {
        insert(type, organizationId, userId, sessionId, method, "SUCCESS", null);
    }

    /** @param reason internal explanation shown to administrators; the person signing in sees a generic message */
    @SystemTransactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(
            AuthenticationEventType type, UUID organizationId, UUID userId, AuthMethod method, String reason) {
        insert(type, organizationId, userId, null, method, "FAILURE", reason);
    }

    private void insert(
            AuthenticationEventType type,
            UUID organizationId,
            UUID userId,
            UUID sessionId,
            AuthMethod method,
            String result,
            String reason) {
        RequestMetadata request = RequestMetadata.current();
        jdbc.sql("""
                        INSERT INTO authentication_events (id, organization_id, user_id, session_id, event_type, result,
                            reason, method, ip_address, user_agent, correlation_id)
                        VALUES (:id, :organizationId, :userId, :sessionId, :type, :result, :reason, :method,
                            cast(:ip AS inet), :userAgent, :correlationId)
                        """)
                .param("id", Ids.next())
                .param("organizationId", organizationId)
                .param("userId", userId)
                .param("sessionId", sessionId)
                .param("type", type.name())
                .param("result", result)
                .param("reason", reason)
                .param("method", method == null ? null : method.name())
                .param("ip", request.ipAddress())
                .param("userAgent", request.userAgent())
                .param("correlationId", request.correlationId())
                .update();
    }
}
