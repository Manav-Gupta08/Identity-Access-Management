package com.iam.oauth;

import com.iam.audit.AuthenticationEventService;
import com.iam.audit.AuthenticationEventType;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.TenantScope;
import com.iam.session.RevocationReason;
import com.iam.session.SessionCookies;
import com.iam.session.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcLogoutAuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

/** Finishes logout started by an application. The return address was already matched against the client's list. */
@Component
class LogoutResponse implements AuthenticationSuccessHandler {

    private final SessionService sessions;
    private final SessionCookies cookies;
    private final AuthenticationEventService events;

    LogoutResponse(SessionService sessions, SessionCookies cookies, AuthenticationEventService events) {
        this.sessions = sessions;
        this.cookies = cookies;
        this.events = events;
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        CurrentAccess.find().filter(AccessContext::isUser).ifPresent(this::endSession);
        cookies.clear(response);
        OidcLogoutAuthenticationToken logout = (OidcLogoutAuthenticationToken) authentication;
        if (!StringUtils.hasText(logout.getPostLogoutRedirectUri())) {
            response.sendRedirect("/signed-out");
            return;
        }
        UriComponentsBuilder target = UriComponentsBuilder.fromUriString(logout.getPostLogoutRedirectUri());
        if (StringUtils.hasText(logout.getState())) {
            target.queryParam("state", "{state}");
        }
        response.sendRedirect(target.encode().buildAndExpand(logout.getState()).toUriString());
    }

    private void endSession(AccessContext access) {
        TenantScope.callAs(
                access.organizationId(),
                access.actorId(),
                () -> sessions.revokeOwn(access.actorId(), access.sessionId(), RevocationReason.LOGOUT));
        events.succeeded(
                AuthenticationEventType.LOGOUT, access.organizationId(), access.actorId(), access.sessionId(), null);
    }
}
