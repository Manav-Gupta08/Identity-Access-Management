package com.iam.oauth;

import com.iam.application.ClientSecrets;
import com.iam.common.config.IamProperties;
import com.iam.common.error.ProblemWriter;
import com.iam.common.web.EphemeralStore;
import com.iam.common.web.RateLimiter;
import com.iam.session.SessionAuthenticationFilter;
import com.iam.session.SessionAuthenticator;
import com.iam.session.SessionCookies;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.authentication.ClientSecretAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2RefreshTokenAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenIntrospectionAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenSingleUseRegistry;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

/** Wires Spring Authorization Server to our storage, policies and screens. */
@Configuration
class AuthorizationServerConfig {

    private static final String CONSENT_PAGE = "/consent";
    private static final String ERROR_PAGE = "/authorization-error";

    @Bean
    AuthorizationServerSettings authorizationServerSettings(IamProperties properties) {
        return AuthorizationServerSettings.builder()
                .issuer(properties.publicUrl().toString())
                .build();
    }

    @Bean
    OAuth2TokenGenerator<OAuth2Token> tokenGenerator(SigningKeys keys, TokenClaims claims) {
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(keys);
        encoder.setJwkSelector(candidates -> keys.signingKey());
        JwtGenerator jwts = new JwtGenerator(encoder);
        jwts.setJwtCustomizer(claims);
        return new DelegatingOAuth2TokenGenerator(jwts, new RefreshTokenIssuer());
    }

    /** Used by the UserInfo endpoint. The management API builds a stricter one that also checks the audience. */
    @Bean
    JwtDecoder jwtDecoder(SigningKeys keys, IamProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(keys).build();
        decoder.setJwtValidator(
                JwtValidators.createDefaultWithIssuer(properties.publicUrl().toString()));
        return decoder;
    }

    @Bean
    SessionRegistry sessionRegistry() {
        return new NoSessionRegistry();
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain authorizationServerChain(
            HttpSecurity http,
            ClientDirectory clients,
            GrantStore grants,
            ConsentStore consents,
            TokenClaims claims,
            AccessValidator accessValidator,
            LogoutResponse logoutResponse,
            BrowserClientCors cors,
            SessionAuthenticator authenticator,
            SessionCookies cookies,
            AuthorizationRequestFilter.Requirements requirements,
            EphemeralStore ephemeral,
            StringRedisTemplate redis,
            RateLimiter rateLimiter,
            ProblemWriter problems,
            IamProperties properties,
            Clock clock)
            throws Exception {
        OAuth2TokenSingleUseRegistry singleUse = new OAuth2TokenSingleUseRegistry(new SingleUseTokenCache(redis));
        OAuth2AuthorizationServerConfigurer server = new OAuth2AuthorizationServerConfigurer();
        http.securityMatcher(server.getEndpointsMatcher())
                .with(
                        server,
                        configurer -> configurer
                                .registeredClientRepository(clients)
                                .authorizationService(grants)
                                .authorizationConsentService(consents)
                                .clientAuthentication(client ->
                                        client.authenticationProviders(AuthorizationServerConfig::useFastSecretHashing))
                                .authorizationEndpoint(endpoint -> endpoint
                                        // Absolute, because behind a proxy the port of the public address is unknown.
                                        .consentPage(properties.publicUrl() + CONSENT_PAGE)
                                        .authorizationCodeRequestAuthenticationValidator(accessValidator)
                                        .errorResponseHandler(AuthorizationServerConfig::explainError))
                                .tokenEndpoint(endpoint -> endpoint.authenticationProviders(
                                        providers -> shareSingleUseState(providers, singleUse)))
                                .tokenIntrospectionEndpoint(endpoint -> endpoint.authenticationProviders(
                                        providers -> isolateIntrospection(providers, grants)))
                                .authorizationServerMetadataEndpoint(
                                        endpoint -> endpoint.authorizationServerMetadataCustomizer(
                                                metadata -> metadata.claims(PublishedMetadata.authorizationServer())))
                                .oidc(oidc -> oidc.providerConfigurationEndpoint(
                                                endpoint -> endpoint.providerConfigurationCustomizer(metadata ->
                                                        metadata.claims(PublishedMetadata.openIdProvider())))
                                        .userInfoEndpoint(endpoint -> endpoint.userInfoMapper(claims::userInfo))
                                        .logoutEndpoint(endpoint -> endpoint.logoutResponseHandler(logoutResponse))))
                .authorizeHttpRequests(requests -> requests
                        // The endpoint answers unauthenticated requests itself, with errors the client understands.
                        .requestMatchers(AuthorizationRequestFilter.ENDPOINT)
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .cors(configurer -> configurer.configurationSource(cors))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .addFilterBefore(
                        new TokenRequestLimiter(
                                rateLimiter, problems, properties.rateLimits().tokenPerIp()),
                        SecurityContextHolderFilter.class)
                .addFilterAfter(
                        new SessionAuthenticationFilter(authenticator, cookies), SecurityContextHolderFilter.class)
                .addFilterAfter(
                        new AuthorizationRequestFilter(requirements, ephemeral, clock),
                        SessionAuthenticationFilter.class);
        return http.build();
    }

    private static void useFastSecretHashing(List<AuthenticationProvider> providers) {
        providers.forEach(provider -> {
            if (provider instanceof ClientSecretAuthenticationProvider secret) {
                secret.setPasswordEncoder(new ClientSecrets());
            }
        });
    }

    private static void shareSingleUseState(
            List<AuthenticationProvider> providers, OAuth2TokenSingleUseRegistry registry) {
        providers.forEach(provider -> {
            if (provider instanceof OAuth2AuthorizationCodeAuthenticationProvider code) {
                code.setTokenSingleUseRegistry(registry);
            } else if (provider instanceof OAuth2RefreshTokenAuthenticationProvider refresh) {
                refresh.setTokenSingleUseRegistry(registry);
            }
        });
    }

    private static void isolateIntrospection(List<AuthenticationProvider> providers, GrantStore grants) {
        providers.replaceAll(provider -> provider instanceof OAuth2TokenIntrospectionAuthenticationProvider
                ? new TenantIntrospection(provider, grants)
                : provider);
    }

    /**
     * Returns errors to the client only if its redirect address was verified. Otherwise the person stays here and
     * reads a page that names the problem by a fixed code, never with text taken from the request.
     */
    private static void explainError(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        OAuth2AuthorizationCodeRequestAuthenticationException failure =
                (OAuth2AuthorizationCodeRequestAuthenticationException) exception;
        OAuth2Error error = failure.getError();
        OAuth2AuthorizationCodeRequestAuthenticationToken original =
                failure.getAuthorizationCodeRequestAuthentication();
        if (original == null || !StringUtils.hasText(original.getRedirectUri())) {
            response.sendRedirect(UriComponentsBuilder.fromPath(ERROR_PAGE)
                    .queryParam("error", error.getErrorCode())
                    .build()
                    .toUriString());
            return;
        }
        UriComponentsBuilder target =
                UriComponentsBuilder.fromUriString(original.getRedirectUri()).queryParam("error", "{error}");
        if (StringUtils.hasText(error.getDescription())) {
            target.queryParam("error_description", "{description}");
        }
        if (StringUtils.hasText(original.getState())) {
            target.queryParam("state", "{state}");
        }
        response.sendRedirect(target.encode()
                .build(Map.of(
                        "error", error.getErrorCode(),
                        "description", String.valueOf(error.getDescription()),
                        "state", String.valueOf(original.getState())))
                .toString());
    }

    /**
     * Spring tracks servlet sessions in memory for its {@code sid} claim. Our sessions live in PostgreSQL and supply
     * that claim themselves, so tracking here would only accumulate entries.
     */
    private static final class NoSessionRegistry implements SessionRegistry {

        @Override
        public List<Object> getAllPrincipals() {
            return List.of();
        }

        @Override
        public List<SessionInformation> getAllSessions(Object principal, boolean includeExpiredSessions) {
            return List.of();
        }

        @Override
        public SessionInformation getSessionInformation(String sessionId) {
            return null;
        }

        @Override
        public void refreshLastRequest(String sessionId) {
            // Nothing is tracked.
        }

        @Override
        public void registerNewSession(String sessionId, Object principal) {
            // Nothing is tracked.
        }

        @Override
        public void removeSessionInformation(String sessionId) {
            // Nothing is tracked.
        }
    }
}
