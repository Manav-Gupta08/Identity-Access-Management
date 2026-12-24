package com.iam.oauth;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Result;
import com.iam.audit.AuditService;
import com.iam.common.crypto.Hashing;
import com.iam.common.persistence.Ids;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.ActorType;
import com.iam.common.security.AuthMethod;
import com.iam.common.tenancy.SystemTransactional;
import java.security.MessageDigest;
import java.security.Principal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores grants with every token reduced to a SHA-256 hash.
 *
 * <p>Spring's own JDBC store keeps tokens in clear text. Here, a token can be found by hashing what the client
 * presents, but none can be read back out. When a grant is loaded, the presented token carries its real value and the
 * others carry a placeholder naming their hash; saving turns either form back into the same hash.
 *
 * <p>Refresh tokens get a row each and keep it after rotation. Seeing a rotated token again means two parties hold it,
 * so the whole grant is revoked.
 */
@Component
class GrantStore implements OAuth2AuthorizationService {

    static final String ORGANIZATION_ATTRIBUTE = "iam.organization-id";

    /** Cannot collide with a real token: what a client presents is always hashed before it is compared. */
    private static final String PLACEHOLDER = "#";

    private static final Duration CONSENT_LIFETIME = Duration.ofMinutes(10);
    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};
    private static final OAuth2TokenType STATE = new OAuth2TokenType(OAuth2ParameterNames.STATE);
    private static final OAuth2TokenType CODE = new OAuth2TokenType(OAuth2ParameterNames.CODE);
    private static final OAuth2TokenType ID_TOKEN = new OAuth2TokenType(OidcParameterNames.ID_TOKEN);

    private static final String SELECT = """
            SELECT g.*, r.token_hash AS refresh_hash, r.issued_at AS refresh_issued_at,
                   r.expires_at AS refresh_expires_at, r.status AS refresh_status
            FROM oauth_authorizations g
            LEFT JOIN refresh_tokens r ON r.authorization_id = g.id AND r.status = 'ACTIVE'
            WHERE\s""";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ClientDirectory clients;
    private final GrantRevocation revocation;
    private final AuditService audit;
    private final Clock clock;

    GrantStore(
            JdbcClient jdbc,
            JsonMapper json,
            ClientDirectory clients,
            GrantRevocation revocation,
            AuditService audit,
            Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clients = clients;
        this.revocation = revocation;
        this.audit = audit;
        this.clock = clock;
    }

    /** The parts of an authorization request needed later in the flow. */
    private record StoredRequest(
            String authorizationUri,
            String clientId,
            String redirectUri,
            Set<String> scopes,
            String state,
            Map<String, Object> additionalParameters) {}

    // ----- saving -----

    @Override
    @SystemTransactional
    public void save(OAuth2Authorization grant) {
        RegisteredClient client = clients.findById(grant.getRegisteredClientId());
        if (client == null) {
            throw new IllegalStateException("The client was disabled while a grant was being processed");
        }
        UUID id = UUID.fromString(grant.getId());
        UUID organizationId = ClientMetadata.organizationId(client);
        GrantPrincipal user = GrantPrincipal.from(grant.getAttribute(Principal.class.getName()));
        OAuth2Authorization.Token<OAuth2AuthorizationCode> code = grant.getToken(OAuth2AuthorizationCode.class);
        OAuth2Authorization.Token<OAuth2AccessToken> access = grant.getAccessToken();
        OAuth2Authorization.Token<OidcIdToken> idToken = grant.getToken(OidcIdToken.class);
        OAuth2Authorization.Token<OAuth2RefreshToken> refresh = grant.getRefreshToken();
        String state = grant.getAttribute(OAuth2ParameterNames.STATE);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("organization_id", organizationId);
        row.put("client_id", UUID.fromString(client.getId()));
        row.put("user_id", user == null ? null : user.userId());
        row.put("session_id", user == null ? null : user.sessionId());
        row.put("principal_name", grant.getPrincipalName());
        row.put("grant_type", grant.getAuthorizationGrantType().getValue());
        row.put("scopes", PgArrays.of(grant.getAuthorizedScopes()));
        row.put("assurance_level", user == null ? null : user.assuranceLevel());
        row.put("auth_methods", user == null ? new String[0] : PgArrays.ofEnums(user.authMethods()));
        row.put("authenticated_at", user == null ? null : Times.utc(user.authenticatedAt()));
        row.put("state_hash", state == null ? null : hashOf(state));
        putToken(row, "code", code);
        putToken(row, "access_token", access);
        row.put(
                "access_token_scopes",
                access == null ? new String[0] : PgArrays.of(access.getToken().getScopes()));
        putToken(row, "id_token", idToken);
        row.put("expires_at", Times.utc(expiry(code, access, idToken, refresh)));

        Map<String, String> jsonColumns = new LinkedHashMap<>();
        jsonColumns.put("authorization_request", request(grant));
        jsonColumns.put("access_token_claims", claims(access));
        jsonColumns.put("id_token_claims", claims(idToken));
        upsert(row, jsonColumns);
        if (refresh != null) {
            saveRefreshToken(id, organizationId, refresh);
        }
        markUsed(client);
    }

    private void putToken(Map<String, Object> row, String prefix, OAuth2Authorization.Token<?> token) {
        OAuth2Token value = token == null ? null : token.getToken();
        row.put(prefix + "_hash", value == null ? null : hashOf(value.getTokenValue()));
        row.put(prefix + "_issued_at", value == null ? null : Times.utc(value.getIssuedAt()));
        row.put(prefix + "_expires_at", value == null ? null : Times.utc(value.getExpiresAt()));
        row.put(prefix + "_invalidated", token != null && token.isInvalidated());
    }

    /** Column names come from the fixed keys above, never from input. */
    private void upsert(Map<String, Object> row, Map<String, String> jsonColumns) {
        List<String> names = Stream.concat(row.keySet().stream(), jsonColumns.keySet().stream())
                .toList();
        String values = Stream.concat(
                        row.keySet().stream().map(name -> ":" + name),
                        jsonColumns.keySet().stream().map(name -> "cast(:" + name + " AS jsonb)"))
                .collect(Collectors.joining(", "));
        String updates = names.stream()
                .filter(name -> !name.equals("id"))
                .map(name -> name + " = EXCLUDED." + name)
                .collect(Collectors.joining(", "));
        jdbc.sql("INSERT INTO oauth_authorizations (" + String.join(", ", names) + ") VALUES (" + values
                        + ") ON CONFLICT (id) DO UPDATE SET " + updates + ", updated_at = now()")
                .params(row)
                .params(jsonColumns)
                .update();
    }

    private void saveRefreshToken(
            UUID grantId, UUID organizationId, OAuth2Authorization.Token<OAuth2RefreshToken> token) {
        byte[] hash = hashOf(token.getToken().getTokenValue());
        if (token.isInvalidated()) {
            jdbc.sql(
                            "UPDATE refresh_tokens SET status = 'REVOKED' WHERE authorization_id = :grantId AND status = 'ACTIVE'")
                    .param("grantId", grantId)
                    .update();
            return;
        }
        jdbc.sql("""
                        UPDATE refresh_tokens SET status = 'ROTATED', rotated_at = now()
                        WHERE authorization_id = :grantId AND status = 'ACTIVE' AND token_hash <> :hash
                        """).param("grantId", grantId).param("hash", hash).update();
        jdbc.sql("""
                        INSERT INTO refresh_tokens (id, organization_id, authorization_id, token_hash, issued_at, expires_at)
                        VALUES (:id, :organizationId, :grantId, :hash, :issuedAt, :expiresAt)
                        ON CONFLICT (token_hash) DO NOTHING
                        """)
                .param("id", Ids.next())
                .param("organizationId", organizationId)
                .param("grantId", grantId)
                .param("hash", hash)
                .param("issuedAt", Times.utc(token.getToken().getIssuedAt()))
                .param("expiresAt", Times.utc(token.getToken().getExpiresAt()))
                .update();
    }

    private void markUsed(RegisteredClient client) {
        jdbc.sql("""
                        UPDATE oauth_clients SET last_used_at = now()
                        WHERE id = :id AND (last_used_at IS NULL OR last_used_at < now() - interval '1 minute')
                        """).param("id", UUID.fromString(client.getId())).update();
    }

    @Override
    @SystemTransactional
    public void remove(OAuth2Authorization grant) {
        jdbc.sql("DELETE FROM oauth_authorizations WHERE id = :id")
                .param("id", UUID.fromString(grant.getId()))
                .update();
    }

    @SystemTransactional
    public int purgeExpired() {
        return jdbc.sql("DELETE FROM oauth_authorizations WHERE expires_at < now() - interval '7 days'")
                .update();
    }

    // ----- loading -----

    @Override
    @SystemTransactional(readOnly = true)
    public OAuth2Authorization findById(String id) {
        return jdbc.sql(SELECT + "g.id = :id")
                .param("id", UUID.fromString(id))
                .query((rs, n) -> map(rs, null, null))
                .optional()
                .orElse(null);
    }

    @Override
    @SystemTransactional
    public OAuth2Authorization findByToken(String token, OAuth2TokenType type) {
        byte[] hash = Hashing.sha256(token);
        if (OAuth2TokenType.REFRESH_TOKEN.equals(type)) {
            return findForRefresh(token, hash);
        }
        String condition;
        if (type == null) {
            condition = "g.id = coalesce((SELECT x.id FROM oauth_authorizations x WHERE x.access_token_hash = :hash),"
                    + " (SELECT x.authorization_id FROM refresh_tokens x WHERE x.token_hash = :hash AND x.status = 'ACTIVE'),"
                    + " (SELECT x.id FROM oauth_authorizations x WHERE x.id_token_hash = :hash))";
        } else if (OAuth2TokenType.ACCESS_TOKEN.equals(type)) {
            condition = "g.access_token_hash = :hash";
        } else if (CODE.equals(type)) {
            condition = "g.code_hash = :hash";
        } else if (ID_TOKEN.equals(type)) {
            condition = "g.id_token_hash = :hash";
        } else if (STATE.equals(type)) {
            condition = "g.state_hash = :hash";
        } else {
            return null;
        }
        return jdbc.sql(SELECT + condition)
                .param("hash", hash)
                .query((rs, n) -> map(rs, token, hash))
                .optional()
                .orElse(null);
    }

    private OAuth2Authorization findForRefresh(String token, byte[] hash) {
        record Found(UUID grantId, String status) {}
        Found found = jdbc.sql("SELECT authorization_id, status FROM refresh_tokens WHERE token_hash = :hash")
                .param("hash", hash)
                .query((rs, n) -> new Found(rs.getObject("authorization_id", UUID.class), rs.getString("status")))
                .optional()
                .orElse(null);
        if (found == null) {
            return null;
        }
        if ("ROTATED".equals(found.status())) {
            reportReuse(found.grantId());
            return null;
        }
        if (!"ACTIVE".equals(found.status())) {
            return null;
        }
        return jdbc.sql(SELECT + "g.id = :id AND g.revoked_at IS NULL")
                .param("id", found.grantId())
                .query((rs, n) -> map(rs, token, hash))
                .optional()
                .orElse(null);
    }

    private void reportReuse(UUID grantId) {
        record Owner(UUID organizationId, UUID clientId, String clientName, UUID userId, String email, boolean live) {}
        Owner owner = jdbc.sql("""
                        SELECT g.organization_id, g.client_id, c.name AS client_name, g.user_id, u.email,
                               g.revoked_at IS NULL AS live
                        FROM oauth_authorizations g
                        JOIN oauth_clients c ON c.id = g.client_id
                        LEFT JOIN users u ON u.id = g.user_id
                        WHERE g.id = :id
                        """).param("id", grantId).query(Owner.class).single();
        revocation.revokeGrant(grantId, "REFRESH_REUSE");
        if (owner.live()) {
            audit.record(AuditEvent.of(AuditEventType.REFRESH_TOKEN_REUSED)
                    .organization(owner.organizationId())
                    .actor(ActorType.CLIENT, owner.clientId(), owner.clientName())
                    .target("USER", owner.userId(), owner.email())
                    .result(Result.DENIED));
        }
    }

    private OAuth2Authorization map(ResultSet rs, String presented, byte[] presentedHash) throws SQLException {
        RegisteredClient client =
                clients.findById(rs.getObject("client_id", UUID.class).toString());
        if (client == null) {
            return null;
        }
        OAuth2Authorization.Builder grant = OAuth2Authorization.withRegisteredClient(client)
                .id(rs.getObject("id", UUID.class).toString())
                .principalName(rs.getString("principal_name"))
                .authorizationGrantType(new AuthorizationGrantType(rs.getString("grant_type")))
                .authorizedScopes(PgArrays.stringSet(rs, "scopes"))
                .attribute(ORGANIZATION_ATTRIBUTE, rs.getObject("organization_id", UUID.class));
        UUID userId = rs.getObject("user_id", UUID.class);
        if (userId != null) {
            grant.attribute(Principal.class.getName(), principal(rs, userId));
        }
        String request = rs.getString("authorization_request");
        if (request != null) {
            grant.attribute(OAuth2AuthorizationRequest.class.getName(), authorizationRequest(request));
        }
        TokenValues values = new TokenValues(presented, presentedHash);
        byte[] state = rs.getBytes("state_hash");
        if (state != null) {
            grant.attribute(OAuth2ParameterNames.STATE, values.of(state));
        }
        byte[] code = rs.getBytes("code_hash");
        if (code != null) {
            boolean invalidated = rs.getBoolean("code_invalidated");
            grant.token(
                    new OAuth2AuthorizationCode(
                            values.of(code), Times.instant(rs, "code_issued_at"), Times.instant(rs, "code_expires_at")),
                    metadata -> metadata.put(OAuth2Authorization.Token.INVALIDATED_METADATA_NAME, invalidated));
        }
        mapAccessToken(rs, grant, values);
        mapIdToken(rs, grant, values);
        byte[] refresh = rs.getBytes("refresh_hash");
        if (refresh != null) {
            boolean revoked = rs.getObject("revoked_at") != null;
            grant.token(
                    new OAuth2RefreshToken(
                            values.of(refresh),
                            Times.instant(rs, "refresh_issued_at"),
                            Times.instant(rs, "refresh_expires_at")),
                    metadata -> metadata.put(OAuth2Authorization.Token.INVALIDATED_METADATA_NAME, revoked));
        }
        return grant.build();
    }

    private void mapAccessToken(ResultSet rs, OAuth2Authorization.Builder grant, TokenValues values)
            throws SQLException {
        byte[] hash = rs.getBytes("access_token_hash");
        if (hash == null) {
            return;
        }
        boolean invalidated = rs.getBoolean("access_token_invalidated");
        Map<String, Object> claims = readClaims(rs.getString("access_token_claims"));
        grant.token(
                new OAuth2AccessToken(
                        OAuth2AccessToken.TokenType.BEARER,
                        values.of(hash),
                        Times.instant(rs, "access_token_issued_at"),
                        Times.instant(rs, "access_token_expires_at"),
                        PgArrays.stringSet(rs, "access_token_scopes")),
                metadata -> {
                    metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims);
                    metadata.put(OAuth2Authorization.Token.INVALIDATED_METADATA_NAME, invalidated);
                });
    }

    private void mapIdToken(ResultSet rs, OAuth2Authorization.Builder grant, TokenValues values) throws SQLException {
        byte[] hash = rs.getBytes("id_token_hash");
        if (hash == null) {
            return;
        }
        boolean invalidated = rs.getBoolean("id_token_invalidated");
        Map<String, Object> claims = readClaims(rs.getString("id_token_claims"));
        grant.token(
                new OidcIdToken(
                        values.of(hash),
                        Times.instant(rs, "id_token_issued_at"),
                        Times.instant(rs, "id_token_expires_at"),
                        claims),
                metadata -> {
                    metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, claims);
                    metadata.put(OAuth2Authorization.Token.INVALIDATED_METADATA_NAME, invalidated);
                });
    }

    private static Authentication principal(ResultSet rs, UUID userId) throws SQLException {
        return new GrantPrincipal(
                userId,
                rs.getObject("session_id", UUID.class),
                rs.getInt("assurance_level"),
                PgArrays.strings(rs, "auth_methods").stream()
                        .map(AuthMethod::valueOf)
                        .collect(Collectors.toUnmodifiableSet()),
                Times.instant(rs, "authenticated_at"));
    }

    // ----- conversion -----

    /** Gives the presented token its real value back and every other token a placeholder. */
    private record TokenValues(String presented, byte[] presentedHash) {

        String of(byte[] hash) {
            return presentedHash != null && MessageDigest.isEqual(hash, presentedHash)
                    ? presented
                    : PLACEHOLDER + HexFormat.of().formatHex(hash);
        }
    }

    private static byte[] hashOf(String value) {
        return value.startsWith(PLACEHOLDER)
                ? HexFormat.of().parseHex(value, PLACEHOLDER.length(), value.length())
                : Hashing.sha256(value);
    }

    private String request(OAuth2Authorization grant) {
        OAuth2AuthorizationRequest request = grant.getAttribute(OAuth2AuthorizationRequest.class.getName());
        return request == null
                ? null
                : json.writeValueAsString(new StoredRequest(
                        request.getAuthorizationUri(),
                        request.getClientId(),
                        request.getRedirectUri(),
                        request.getScopes(),
                        request.getState(),
                        request.getAdditionalParameters()));
    }

    private OAuth2AuthorizationRequest authorizationRequest(String stored) {
        StoredRequest request = json.readValue(stored, StoredRequest.class);
        return OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri(request.authorizationUri())
                .clientId(request.clientId())
                .redirectUri(request.redirectUri())
                .scopes(request.scopes())
                .state(request.state())
                .additionalParameters(
                        request.additionalParameters() == null ? Map.of() : request.additionalParameters())
                .build();
    }

    /** Times are stored as epoch seconds, the form they have inside a JWT. */
    private String claims(OAuth2Authorization.Token<?> token) {
        if (token == null) {
            return null;
        }
        Map<String, Object> claims = Objects.requireNonNullElse(token.getClaims(), Map.of());
        Map<String, Object> plain = new LinkedHashMap<>();
        claims.forEach((name, value) -> plain.put(name, toEpochSeconds(value)));
        return json.writeValueAsString(plain);
    }

    private static Object toEpochSeconds(Object value) {
        return switch (value) {
            case Instant instant -> instant.getEpochSecond();
            case Date date -> date.toInstant().getEpochSecond();
            default -> value;
        };
    }

    /** Spring casts these claims without converting them, so each needs exactly the type it was created with. */
    private Map<String, Object> readClaims(String stored) {
        Map<String, Object> claims = json.readValue(stored, JSON_OBJECT);
        for (String name : List.of(JwtClaimNames.IAT, JwtClaimNames.EXP, JwtClaimNames.NBF)) {
            claims.computeIfPresent(name, (key, value) -> Instant.ofEpochSecond(((Number) value).longValue()));
        }
        claims.computeIfPresent(
                IdTokenClaimNames.AUTH_TIME,
                (key, value) -> Date.from(Instant.ofEpochSecond(((Number) value).longValue())));
        return claims;
    }

    private Instant expiry(OAuth2Authorization.Token<?>... tokens) {
        return Arrays.stream(tokens)
                .filter(token -> token != null && token.getToken().getExpiresAt() != null)
                .map(token -> token.getToken().getExpiresAt())
                .max(Instant::compareTo)
                .orElseGet(() -> clock.instant().plus(CONSENT_LIFETIME));
    }
}
