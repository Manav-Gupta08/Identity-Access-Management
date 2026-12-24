package com.iam.oauth;

import com.iam.application.ClientsRevoked;
import com.iam.session.SessionsRevoked;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Ends grants. Listens inside the transaction that ends a session or client, so tokens never outlive either. */
@Component
class GrantRevocation {

    private final JdbcClient jdbc;

    GrantRevocation(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(SessionsRevoked event) {
        revoke("session_id = ANY (:ids)", event.sessionIds(), event.reason());
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(ClientsRevoked event) {
        revoke("client_id = ANY (:ids)", event.clientIds(), event.reason());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeGrant(UUID authorizationId, String reason) {
        revoke("id = ANY (:ids)", List.of(authorizationId), reason);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeForUser(UUID userId, Collection<UUID> clientIds, String reason) {
        jdbc.sql("""
                        UPDATE oauth_authorizations SET revoked_at = now(), revoked_reason = :reason,
                            access_token_invalidated = true, code_invalidated = true, updated_at = now()
                        WHERE user_id = :userId AND client_id = ANY (:clientIds) AND revoked_at IS NULL
                        """)
                .param("reason", reason)
                .param("userId", userId)
                .param("clientIds", clientIds.toArray(UUID[]::new))
                .update();
    }

    /**
     * ID tokens stay valid as logout hints. Refresh tokens need no update of their own: a grant with revoked_at set is
     * never loaded for refresh.
     */
    private void revoke(String condition, Collection<UUID> ids, String reason) {
        jdbc.sql("UPDATE oauth_authorizations SET revoked_at = now(), revoked_reason = :reason,"
                        + " access_token_invalidated = true, code_invalidated = true, updated_at = now()"
                        + " WHERE revoked_at IS NULL AND " + condition)
                .param("reason", reason)
                .param("ids", ids.toArray(UUID[]::new))
                .update();
    }
}
