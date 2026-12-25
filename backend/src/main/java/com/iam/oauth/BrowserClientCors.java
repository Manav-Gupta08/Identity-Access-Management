package com.iam.oauth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iam.common.persistence.Caches;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * Lets browser-based clients call the token and UserInfo endpoints from their own origin, and nobody else's. Origins
 * come from registered redirect addresses. Cookies are never allowed across origins; public metadata is open to all.
 */
@Component
class BrowserClientCors implements CorsConfigurationSource {

    private static final Set<String> CLIENT_ENDPOINTS = Set.of("/oauth2/token", "/oauth2/revoke", "/userinfo");
    private static final Boolean KEY = Boolean.TRUE;

    private final Cache<Boolean, Set<String>> origins =
            Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(1)).build();
    private final ClientDirectory clients;

    BrowserClientCors(ClientDirectory clients) {
        this.clients = clients;
    }

    private Set<String> origins() {
        return clients.publicClientRedirects().stream()
                .map(URI::create)
                .filter(uri -> uri.getHost() != null)
                .map(uri -> uri.getScheme() + "://" + uri.getAuthority())
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public CorsConfiguration getCorsConfiguration(HttpServletRequest request) {
        String path = request.getRequestURI();
        CorsConfiguration cors = new CorsConfiguration();
        cors.setMaxAge(Duration.ofHours(1));
        if (path.startsWith("/.well-known/") || path.equals("/oauth2/jwks")) {
            cors.addAllowedOrigin(CorsConfiguration.ALL);
            cors.setAllowedMethods(List.of("GET"));
            return cors;
        }
        if (CLIENT_ENDPOINTS.contains(path)) {
            cors.setAllowedOrigins(List.copyOf(Caches.get(origins, KEY, key -> origins())));
            cors.setAllowedMethods(List.of("GET", "POST"));
            cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
            return cors;
        }
        return null;
    }
}
