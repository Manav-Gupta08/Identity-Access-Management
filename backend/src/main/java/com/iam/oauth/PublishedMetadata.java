package com.iam.oauth;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Narrows the discovery documents to what clients can actually use here. The framework announces everything it
 * implements, including client authentication methods and grants that no client can be registered for.
 */
final class PublishedMetadata {

    private static final List<String> SECRET_METHODS = List.of("client_secret_basic", "client_secret_post");
    private static final Set<String> UNSUPPORTED = Set.of(
            "tls_client_certificate_bound_access_tokens", "dpop_signing_alg_values_supported", "mtls_endpoint_aliases");

    private static final Map<String, Object> COMMON = Map.of(
            "token_endpoint_auth_methods_supported",
            List.of("client_secret_basic", "client_secret_post", "none"),
            "revocation_endpoint_auth_methods_supported",
            List.of("client_secret_basic", "client_secret_post", "none"),
            "introspection_endpoint_auth_methods_supported",
            SECRET_METHODS,
            "grant_types_supported",
            List.of("authorization_code", "refresh_token", "client_credentials"),
            "scopes_supported",
            List.of("openid", "profile", "email", "roles", "offline_access"));

    private static final Map<String, Object> OPENID = Map.of(
            "acr_values_supported",
            List.of(TokenClaims.acr(1), TokenClaims.acr(2)),
            "claims_supported",
            List.of(
                    "sub",
                    "iss",
                    "aud",
                    "exp",
                    "iat",
                    "auth_time",
                    "nonce",
                    "acr",
                    "amr",
                    "sid",
                    "name",
                    "preferred_username",
                    "email",
                    "email_verified",
                    TokenClaims.ORGANIZATION_CLAIM,
                    "roles",
                    "permissions"));

    private PublishedMetadata() {}

    static Consumer<Map<String, Object>> authorizationServer() {
        return claims -> {
            claims.keySet().removeAll(UNSUPPORTED);
            claims.putAll(COMMON);
        };
    }

    static Consumer<Map<String, Object>> openIdProvider() {
        return authorizationServer().andThen(claims -> claims.putAll(OPENID));
    }
}
