package com.iam.oauth;

import com.iam.application.ApplicationAccess;
import com.iam.application.ApplicationAccess.Facts;
import com.iam.common.security.AuthMethod;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.oauth.ApplicationGate.Decision;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

/**
 * Fills tokens with current data and refuses to issue them once access has ended. Because this runs for every token,
 * a refresh re-checks everything a sign-in would.
 */
@Component
class TokenClaims implements OAuth2TokenCustomizer<JwtEncodingContext> {

    static final String ROLES_SCOPE = "roles";
    static final String ORGANIZATION_CLAIM = "org_id";

    private static final String ACR_PREFIX = "urn:iam:aal:";

    private final ApplicationGate gate;
    private final ApplicationAccess access;
    private final PlatformScopes platformScopes;

    TokenClaims(ApplicationGate gate, ApplicationAccess access, PlatformScopes platformScopes) {
        this.gate = gate;
        this.access = access;
        this.platformScopes = platformScopes;
    }

    static String acr(int assuranceLevel) {
        return ACR_PREFIX + assuranceLevel;
    }

    /** @return the level a requested {@code acr_values} entry stands for, or 0 if it is not one of ours */
    static int levelOf(String acr) {
        return acr.equals(acr(2)) ? 2 : acr.equals(acr(1)) ? 1 : 0;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        RegisteredClient client = context.getRegisteredClient();
        GrantPrincipal user = GrantPrincipal.from(context.getPrincipal());
        boolean accessToken = OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType());
        boolean idToken =
                OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue());
        context.getClaims()
                .claim(ORGANIZATION_CLAIM, ClientMetadata.organizationId(client).toString());
        if (accessToken) {
            context.getClaims().audience(audience(client, context.getAuthorizedScopes()));
            context.getClaims().claim("client_id", client.getClientId());
        }
        if (user == null) {
            return;
        }
        Facts facts = accessToken ? requireAccess(client, user) : currentFacts(client, user);
        if (idToken) {
            describeAuthentication(context.getClaims(), user);
        }
        profile(facts, context.getAuthorizedScopes()).forEach((name, value) -> {
            // Access tokens travel to resource servers, which need authority but not contact details.
            if (idToken || name.equals("roles") || name.equals("permissions")) {
                context.getClaims().claim(name, value);
            }
        });
    }

    private void describeAuthentication(JwtClaimsSet.Builder claims, GrantPrincipal user) {
        claims.claim("auth_time", user.authenticatedAt().getEpochSecond());
        claims.claim("acr", acr(user.assuranceLevel()));
        Set<String> references = new TreeSet<>();
        user.authMethods().stream().map(AuthMethod::reference).forEach(references::add);
        if (user.assuranceLevel() > 1) {
            references.add("mfa");
        }
        claims.claim("amr", List.copyOf(references));
        if (user.sessionId() != null) {
            claims.claim("sid", user.sessionId().toString());
        }
    }

    /** The UserInfo endpoint answers from the database, so it stays correct for as long as the token lives. */
    OidcUserInfo userInfo(OidcUserInfoAuthenticationContext context) {
        UUID userId = UUID.fromString(context.getAuthorization().getPrincipalName());
        UUID organizationId =
                Objects.requireNonNull(context.getAuthorization().getAttribute(GrantStore.ORGANIZATION_ATTRIBUTE));
        Facts facts = access.facts(organizationId, applicationOf(context), userId)
                .filter(found -> found.accountActive() && found.membershipActive())
                .orElseThrow(() -> new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_TOKEN));
        OidcUserInfo.Builder info = OidcUserInfo.builder().subject(userId.toString());
        info.claim(ORGANIZATION_CLAIM, organizationId.toString());
        profile(facts, context.getAccessToken().getScopes()).forEach(info::claim);
        return info.build();
    }

    private UUID applicationOf(OidcUserInfoAuthenticationContext context) {
        return platformScopes.applicationOf(
                UUID.fromString(context.getAuthorization().getRegisteredClientId()));
    }

    private static Map<String, Object> profile(Facts facts, Set<String> scopes) {
        Map<String, Object> claims = new LinkedHashMap<>();
        if (scopes.contains(OidcScopes.PROFILE)) {
            claims.put("name", facts.displayName());
            claims.put("preferred_username", facts.email());
        }
        if (scopes.contains(OidcScopes.EMAIL)) {
            claims.put("email", facts.email());
            // Accounts become active only by proving control of their address.
            claims.put("email_verified", facts.accountActive());
        }
        if (scopes.contains(ROLES_SCOPE)) {
            Set<String> roles = new TreeSet<>(facts.organizationRoles());
            roles.addAll(facts.applicationRoles());
            claims.put("roles", List.copyOf(roles));
            claims.put("permissions", List.copyOf(facts.applicationPermissions()));
        }
        return claims;
    }

    private Facts requireAccess(RegisteredClient client, GrantPrincipal user) {
        Decision decision = gate.decide(client, user);
        if (!decision.allowed()) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT, "Access to this application has ended", null));
        }
        return decision.facts();
    }

    private Facts currentFacts(RegisteredClient client, GrantPrincipal user) {
        return access.facts(ClientMetadata.organizationId(client), ClientMetadata.applicationId(client), user.userId())
                .orElseThrow(() -> new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT));
    }

    private List<String> audience(RegisteredClient client, Set<String> scopes) {
        String configured = ClientMetadata.audience(client);
        String own = configured == null ? client.getClientId() : configured;
        return platformScopes.containsAny(scopes) ? List.of(PlatformScopes.AUDIENCE, own) : List.of(own);
    }

    /** Knows which scopes are permissions of the management API. */
    @Component
    static class PlatformScopes {

        /** Audience of access tokens the management API accepts. */
        static final String AUDIENCE = "urn:iam:api";

        private final JdbcClient jdbc;
        private volatile Set<String> keys;

        PlatformScopes(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        /** The built-in catalogue only changes with a migration, so one read per process is enough. */
        boolean containsAny(Set<String> scopes) {
            Set<String> known = keys;
            if (known == null) {
                known = Set.copyOf(jdbc.sql("SELECT key FROM permissions WHERE application_id IS NULL")
                        .query(String.class)
                        .list());
                keys = known;
            }
            return scopes.stream().anyMatch(known::contains);
        }

        @SystemTransactional(readOnly = true)
        public UUID applicationOf(UUID clientId) {
            return jdbc.sql("SELECT application_id FROM oauth_clients WHERE id = :id")
                    .param("id", clientId)
                    .query(UUID.class)
                    .single();
        }
    }
}
