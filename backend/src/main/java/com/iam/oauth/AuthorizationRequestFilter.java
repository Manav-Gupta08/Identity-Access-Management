package com.iam.oauth;

import com.iam.common.crypto.SecureTokens;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.common.web.EphemeralStore;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Sends the browser to the web app whenever a person has something to do before an authorization request can proceed:
 * sign in, switch organization, reach a higher assurance level or prove themselves again.
 *
 * <p>With {@code prompt=none} no interaction is allowed, so the request passes through and the protocol endpoint
 * answers with the matching error.
 */
class AuthorizationRequestFilter extends OncePerRequestFilter {

    static final String ENDPOINT = "/oauth2/authorize";

    private static final String REAUTH_PARAMETER = "iam_reauth";
    private static final String REAUTH = "reauth";
    private static final Duration REAUTH_LIFETIME = Duration.ofMinutes(15);

    private final Requirements requirements;
    private final EphemeralStore ephemeral;
    private final Clock clock;

    AuthorizationRequestFilter(Requirements requirements, EphemeralStore ephemeral, Clock clock) {
        this.requirements = requirements;
        this.ephemeral = ephemeral;
        this.clock = clock;
    }

    private record Reauthentication(long requestedAt) {}

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.GET.matches(request.getMethod())
                || !ENDPOINT.equals(request.getRequestURI())
                || values(request, "prompt").contains("none");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Requirements.Client client =
                requirements.of(request.getParameter("client_id")).orElse(null);
        if (client == null) {
            // Unknown client: the endpoint itself explains the problem without redirecting anywhere.
            chain.doFilter(request, response);
            return;
        }
        AccessContext access =
                CurrentAccess.find().filter(AccessContext::isUser).orElse(null);
        boolean freshRequired = freshAuthenticationRequired(request, access);
        if (access == null || !access.requiredActions().isEmpty()) {
            interact(request, response, "/login", freshRequired, client.organizationSlug());
        } else if (!access.organizationId().equals(client.organizationId())) {
            interact(request, response, "/login", freshRequired, client.organizationSlug());
        } else if (access.assuranceLevel() < Math.max(client.assuranceLevel(), requestedLevel(request))) {
            interact(request, response, "/step-up", false, null);
        } else if (freshRequired) {
            interact(request, response, "/step-up", true, null);
        } else {
            chain.doFilter(request, response);
        }
    }

    private boolean freshAuthenticationRequired(HttpServletRequest request, AccessContext access) {
        String maxAge = request.getParameter("max_age");
        boolean demanded = values(request, "prompt").contains("login");
        if (!demanded && access != null && maxAge != null && maxAge.matches("\\d{1,9}")) {
            demanded = access.reauthenticatedAt()
                    .plusSeconds(Long.parseLong(maxAge))
                    .isBefore(clock.instant());
        }
        if (!demanded) {
            return false;
        }
        // The browser came back after we asked. Accept only a proof given later than that moment.
        String id = request.getParameter(REAUTH_PARAMETER);
        Optional<Reauthentication> asked =
                id == null ? Optional.empty() : ephemeral.get(REAUTH, id, Reauthentication.class);
        return access == null
                || asked.isEmpty()
                || access.reauthenticatedAt()
                        .isBefore(Instant.ofEpochMilli(asked.get().requestedAt()));
    }

    private void interact(
            HttpServletRequest request, HttpServletResponse response, String page, boolean fresh, String organization)
            throws IOException {
        UriComponentsBuilder resume = UriComponentsBuilder.fromPath(ENDPOINT).query(request.getQueryString());
        if (fresh) {
            String id = SecureTokens.token();
            ephemeral.put(REAUTH, id, new Reauthentication(clock.millis()), REAUTH_LIFETIME);
            resume.replaceQueryParam(REAUTH_PARAMETER, id);
        }
        UriComponentsBuilder target = UriComponentsBuilder.fromPath(page).queryParam("continue", "{continue}");
        if (organization != null) {
            target.queryParam("organization", organization);
        }
        response.setHeader("Cache-Control", "no-store");
        response.sendRedirect(
                target.encode().buildAndExpand(resume.build(true).toUriString()).toUriString());
    }

    private static int requestedLevel(HttpServletRequest request) {
        return values(request, "acr_values").stream()
                .mapToInt(TokenClaims::levelOf)
                .max()
                .orElse(0);
    }

    private static List<String> values(HttpServletRequest request, String name) {
        String value = request.getParameter(name);
        return value == null ? List.of() : Arrays.asList(value.split(" "));
    }

    /** What a client's application demands before anyone reaches it. */
    @Component
    static class Requirements {

        private final ClientDirectory clients;
        private final JdbcClient jdbc;

        Requirements(ClientDirectory clients, JdbcClient jdbc) {
            this.clients = clients;
            this.jdbc = jdbc;
        }

        record Client(UUID organizationId, String organizationSlug, int assuranceLevel) {}

        @SystemTransactional(readOnly = true)
        public Optional<Client> of(String clientId) {
            RegisteredClient client = clientId == null ? null : clients.findByClientId(clientId);
            return client == null
                    ? Optional.empty()
                    : jdbc.sql("""
                                    SELECT o.id AS organization_id, o.slug AS organization_slug,
                                           a.required_assurance_level AS assurance_level
                                    FROM applications a JOIN organizations o ON o.id = a.organization_id
                                    WHERE a.id = :id
                                    """)
                            .param("id", ClientMetadata.applicationId(client))
                            .query(Client.class)
                            .optional();
        }
    }
}
