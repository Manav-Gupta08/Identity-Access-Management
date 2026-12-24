package com.iam.session;

import com.iam.common.security.AccessAuthentication;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates browser requests from the session cookie. A request carrying a bearer token ignores the cookie
 * entirely, which is what makes it safe to exempt bearer requests from CSRF protection.
 */
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionAuthenticator authenticator;
    private final SessionCookies cookies;

    public SessionAuthenticationFilter(SessionAuthenticator authenticator, SessionCookies cookies) {
        this.authenticator = authenticator;
        this.cookies = cookies;
    }

    public static boolean hasBearerToken(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        return header != null && header.regionMatches(true, 0, "Bearer ", 0, 7);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = cookies.read(request);
        if (token != null && !hasBearerToken(request)) {
            authenticator
                    .authenticate(token, request.getRemoteAddr())
                    .ifPresentOrElse(
                            access -> {
                                SecurityContext context = SecurityContextHolder.createEmptyContext();
                                context.setAuthentication(new AccessAuthentication(access));
                                SecurityContextHolder.setContext(context);
                            },
                            () -> cookies.clear(response));
        }
        chain.doFilter(request, response);
    }
}
