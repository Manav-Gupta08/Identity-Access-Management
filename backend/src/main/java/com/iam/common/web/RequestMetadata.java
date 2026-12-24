package com.iam.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Where a request came from. The address is trustworthy only as far as the reverse proxy is; the user agent is
 * whatever the client claims and must never be treated as proof of device identity.
 */
public record RequestMetadata(String ipAddress, String userAgent, String correlationId) {

    private static final RequestMetadata NONE = new RequestMetadata(null, null, null);
    private static final int MAX_USER_AGENT = 512;

    public static RequestMetadata current() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return of(attributes.getRequest());
        }
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        return correlationId == null ? NONE : new RequestMetadata(null, null, correlationId);
    }

    public static RequestMetadata of(HttpServletRequest request) {
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent != null && agent.length() > MAX_USER_AGENT) {
            agent = agent.substring(0, MAX_USER_AGENT);
        }
        return new RequestMetadata(request.getRemoteAddr(), agent, MDC.get(CorrelationIdFilter.MDC_KEY));
    }
}
