package com.iam.oauth;

import com.iam.common.security.CurrentAccess;
import com.iam.oauth.ApplicationGate.Decision;
import java.util.function.Consumer;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.stereotype.Component;

/**
 * Checks application access while an authorization request is processed.
 *
 * <p>A custom validator takes the place of Spring's checks of the redirect address and the scopes, so this one runs
 * them itself, first. By the time a refusal is sent to the redirect address, that address is known to be registered.
 */
@Component
class AccessValidator implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {

    private static final String INTERACTION_REQUIRED = "interaction_required";

    private final Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> protocolChecks =
            new OAuth2AuthorizationCodeRequestAuthenticationValidator();
    private final ApplicationGate gate;

    AccessValidator(ApplicationGate gate) {
        this.gate = gate;
    }

    @Override
    public void accept(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        protocolChecks.accept(context);
        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        GrantPrincipal user = GrantPrincipal.from((Authentication) request.getPrincipal());
        if (user == null) {
            // Not signed in; the endpoint handles that itself.
            return;
        }
        boolean actionPending = CurrentAccess.find()
                .map(access -> !access.requiredActions().isEmpty())
                .orElse(false);
        if (actionPending) {
            throw refuse(INTERACTION_REQUIRED, "The user has to finish setting up their account", request);
        }
        Decision decision = gate.decide(context.getRegisteredClient(), user);
        if (!decision.allowed()) {
            String code = "assurance_level".equals(decision.refusal())
                    ? INTERACTION_REQUIRED
                    : OAuth2ErrorCodes.ACCESS_DENIED;
            throw refuse(code, "The user may not access this application", request);
        }
    }

    private static OAuth2AuthorizationCodeRequestAuthenticationException refuse(
            String code, String description, OAuth2AuthorizationCodeRequestAuthenticationToken request) {
        return new OAuth2AuthorizationCodeRequestAuthenticationException(
                new OAuth2Error(code, description, null), request);
    }
}
