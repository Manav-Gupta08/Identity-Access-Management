package com.iam.oauth;

import com.iam.common.crypto.Hashing;
import com.iam.common.persistence.PgArrays;
import com.iam.common.security.AccessAuthentication;
import com.iam.common.security.AccessContext;
import com.iam.common.security.ActorType;
import com.iam.common.tenancy.SystemTransactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Turns an access token presented to the management API into a caller. The signature was already verified; this adds a
 * database check, so revoking a client or token cuts it off at once instead of when the token expires.
 *
 * <p>Only client-credentials tokens qualify. A token issued to an application on behalf of a user must not give that
 * application the user's administrative power here.
 */
@Component
public class MachineAccess {

    private final JdbcClient jdbc;

    MachineAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @SystemTransactional(readOnly = true)
    public AbstractAuthenticationToken authenticate(Jwt token) {
        return jdbc.sql("""
                        SELECT c.id, c.name, g.organization_id, o.slug, o.authz_version,
                               ARRAY(SELECT p.key FROM permissions p
                                     WHERE p.application_id IS NULL AND p.key = ANY (g.access_token_scopes)
                                       AND p.key = ANY (c.scopes))::text[] AS permissions
                        FROM oauth_authorizations g
                        JOIN oauth_clients c ON c.id = g.client_id AND c.status = 'ACTIVE'
                        JOIN applications a ON a.id = c.application_id AND a.status = 'ACTIVE'
                        JOIN organizations o ON o.id = g.organization_id AND o.status = 'ACTIVE'
                        WHERE g.access_token_hash = :hash AND NOT g.access_token_invalidated
                          AND g.access_token_expires_at > now() AND g.grant_type = 'client_credentials'
                        """)
                .param("hash", Hashing.sha256(token.getTokenValue()))
                .query((rs, n) -> new AccessAuthentication(context(rs)))
                .optional()
                .orElseThrow(() -> new InvalidBearerTokenException("The access token is not valid here"));
    }

    private static AccessContext context(ResultSet rs) throws SQLException {
        return new AccessContext(
                ActorType.CLIENT,
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("name"),
                rs.getObject("organization_id", UUID.class),
                rs.getString("slug"),
                rs.getLong("authz_version"),
                null,
                null,
                Set.of(),
                new HashSet<>(PgArrays.strings(rs, "permissions")),
                1,
                Set.of(),
                Set.of(),
                null,
                null,
                Duration.ZERO,
                null,
                null,
                Map.of());
    }
}
