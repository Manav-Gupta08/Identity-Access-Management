package com.iam.oauth;

import java.util.UUID;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenIntrospection;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenIntrospectionAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

/**
 * Limits token introspection to the caller's own organization. By default any authenticated client could look into
 * any token on the server, which would leak across tenants; a foreign token now looks the same as an unknown one.
 */
class TenantIntrospection implements AuthenticationProvider {

    private final AuthenticationProvider delegate;
    private final GrantStore grants;

    TenantIntrospection(AuthenticationProvider delegate, GrantStore grants) {
        this.delegate = delegate;
        this.grants = grants;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        OAuth2TokenIntrospectionAuthenticationToken request =
                (OAuth2TokenIntrospectionAuthenticationToken) authentication;
        RegisteredClient client =
                request.getPrincipal() instanceof OAuth2ClientAuthenticationToken caller && caller.isAuthenticated()
                        ? caller.getRegisteredClient()
                        : null;
        if (client != null) {
            OAuth2Authorization grant = grants.findByToken(request.getToken(), null);
            UUID owner = grant == null ? null : grant.getAttribute(GrantStore.ORGANIZATION_ATTRIBUTE);
            if (owner != null && !owner.equals(ClientMetadata.organizationId(client))) {
                return new OAuth2TokenIntrospectionAuthenticationToken(
                        request.getToken(),
                        (Authentication) request.getPrincipal(),
                        OAuth2TokenIntrospection.builder().build());
            }
        }
        return delegate.authenticate(authentication);
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return delegate.supports(authentication);
    }
}
