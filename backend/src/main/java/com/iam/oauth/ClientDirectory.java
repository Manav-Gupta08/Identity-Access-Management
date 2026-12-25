package com.iam.oauth;

import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.tenancy.SystemTransactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;

/**
 * Presents our clients to the authorization server. Only active clients of enabled applications in active
 * organizations exist as far as the protocol is concerned, so disabling any of the three takes effect immediately.
 */
@Component
class ClientDirectory implements RegisteredClientRepository {

    private static final Duration CODE_LIFETIME = Duration.ofMinutes(1);

    private static final String QUERY = """
            SELECT c.*, a.audience
            FROM oauth_clients c
            JOIN applications a ON a.id = c.application_id AND a.status = 'ACTIVE'
            JOIN organizations o ON o.id = c.organization_id AND o.status = 'ACTIVE'
            WHERE c.status = 'ACTIVE' AND\s""";

    private final JdbcClient jdbc;

    ClientDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(RegisteredClient registeredClient) {
        throw new UnsupportedOperationException("Clients are managed through the application module");
    }

    @Override
    @SystemTransactional(readOnly = true)
    public RegisteredClient findById(String id) {
        return jdbc.sql(QUERY + "c.id = :id")
                .param("id", UUID.fromString(id))
                .query((rs, n) -> map(rs))
                .optional()
                .orElse(null);
    }

    @Override
    @SystemTransactional(readOnly = true)
    public RegisteredClient findByClientId(String clientId) {
        return jdbc.sql(QUERY + "c.client_id = :clientId")
                .param("clientId", clientId)
                .query((rs, n) -> map(rs))
                .optional()
                .orElse(null);
    }

    /** Redirect addresses of public clients, from which their allowed browser origins are derived. */
    @SystemTransactional(readOnly = true)
    public List<String> publicClientRedirects() {
        return jdbc.sql("""
                        SELECT DISTINCT unnest(c.redirect_uris) FROM oauth_clients c
                        JOIN applications a ON a.id = c.application_id AND a.status = 'ACTIVE'
                        WHERE c.type = 'PUBLIC' AND c.status = 'ACTIVE'
                        """).query(String.class).list();
    }

    private static RegisteredClient map(ResultSet rs) throws SQLException {
        String audience = rs.getString("audience");
        ClientSettings.Builder settings = ClientSettings.builder()
                .requireProofKey(true)
                .requireAuthorizationConsent(rs.getBoolean("require_consent"))
                .setting(ClientMetadata.ORGANIZATION, rs.getObject("organization_id", UUID.class))
                .setting(ClientMetadata.APPLICATION, rs.getObject("application_id", UUID.class));
        if (audience != null) {
            settings.setting(ClientMetadata.AUDIENCE, audience);
        }
        return RegisteredClient.withId(rs.getObject("id", UUID.class).toString())
                .clientId(rs.getString("client_id"))
                .clientName(rs.getString("name"))
                .clientSecret(rs.getString("secret_hash"))
                .clientIdIssuedAt(Times.instant(rs, "created_at"))
                .clientAuthenticationMethod(new ClientAuthenticationMethod(rs.getString("auth_method")))
                .authorizationGrantTypes(
                        grants -> addAll(grants, AuthorizationGrantType::new, stringsUnchecked(rs, "grant_types")))
                .scopes(scopes -> scopes.addAll(stringsUnchecked(rs, "scopes")))
                .redirectUris(uris -> uris.addAll(stringsUnchecked(rs, "redirect_uris")))
                .postLogoutRedirectUris(uris -> uris.addAll(stringsUnchecked(rs, "post_logout_redirect_uris")))
                .clientSettings(settings.build())
                .tokenSettings(TokenSettings.builder()
                        .authorizationCodeTimeToLive(CODE_LIFETIME)
                        .accessTokenFormat(OAuth2TokenFormat.SELF_CONTAINED)
                        .accessTokenTimeToLive(Duration.ofSeconds(rs.getInt("access_token_ttl_seconds")))
                        .refreshTokenTimeToLive(Duration.ofSeconds(rs.getInt("refresh_token_ttl_seconds")))
                        .reuseRefreshTokens(false)
                        .idTokenSignatureAlgorithm(SignatureAlgorithm.RS256)
                        .build())
                .build();
    }

    private static <T> void addAll(Set<T> target, Function<String, T> convert, List<String> values) {
        values.stream().map(convert).forEach(target::add);
    }

    private static List<String> stringsUnchecked(ResultSet rs, String column) {
        try {
            return PgArrays.strings(rs, column);
        } catch (SQLException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
