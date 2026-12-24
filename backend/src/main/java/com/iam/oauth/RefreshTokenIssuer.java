package com.iam.oauth;

import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.OAuth2RefreshTokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

/** Issues a refresh token only to clients that asked for {@code offline_access}, as OpenID Connect intends. */
final class RefreshTokenIssuer implements OAuth2TokenGenerator<OAuth2RefreshToken> {

    static final String OFFLINE_ACCESS = "offline_access";

    private final OAuth2RefreshTokenGenerator delegate = new OAuth2RefreshTokenGenerator();

    @Override
    public OAuth2RefreshToken generate(OAuth2TokenContext context) {
        if (!OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())) {
            return null;
        }
        boolean rotating = AuthorizationGrantType.REFRESH_TOKEN.equals(context.getAuthorizationGrantType());
        boolean requested = context.getAuthorizedScopes().contains(OFFLINE_ACCESS)
                || !context.getAuthorizedScopes().contains(OidcScopes.OPENID);
        return rotating || requested ? delegate.generate(context) : null;
    }
}
