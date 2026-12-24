package com.iam.config;

import com.iam.common.config.IamProperties;
import com.iam.common.error.ErrorCode;
import com.iam.common.error.ProblemWriter;
import com.iam.common.security.TenantScopeFilter;
import com.iam.oauth.ApiTokenDecoder;
import com.iam.oauth.MachineAccess;
import com.iam.session.SessionAuthenticationFilter;
import com.iam.session.SessionAuthenticator;
import com.iam.session.SessionCookies;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * Protects the management API. Browsers authenticate with the session cookie and must echo a CSRF token; machine
 * clients present a bearer token, in which case the cookie is ignored. What each caller may do is decided per
 * endpoint by {@link com.iam.authorization.AuthorizationInterceptor}.
 */
@Configuration
class ApiSecurityConfig {

    @Bean
    @Order(10)
    SecurityFilterChain apiChain(
            HttpSecurity http,
            SessionAuthenticator authenticator,
            SessionCookies cookies,
            ApiTokenDecoder tokenDecoder,
            MachineAccess machineAccess,
            ProblemWriter problems,
            IamProperties properties)
            throws Exception {
        CookieCsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfTokens.setCookieCustomizer(cookie ->
                cookie.secure(properties.cookies().secure()).sameSite("Strict").path("/"));
        http.securityMatcher("/api/**")
                .csrf(csrf -> csrf.spa()
                        .csrfTokenRepository(csrfTokens)
                        .ignoringRequestMatchers(SessionAuthenticationFilter::hasBearerToken))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.contentSecurityPolicy(
                                csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(requests -> requests.requestMatchers("/api/v1/auth/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.OPTIONS)
                        .denyAll()
                        .anyRequest()
                        .authenticated())
                .oauth2ResourceServer(server -> server.jwt(jwt -> jwt.decoder(tokenDecoder::decode)
                                .jwtAuthenticationConverter(machineAccess::authenticate))
                        .authenticationEntryPoint(
                                (request, response, ex) -> problems.write(response, ErrorCode.UNAUTHENTICATED)))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(
                                (request, response, ex) -> problems.write(response, ErrorCode.UNAUTHENTICATED))
                        .accessDeniedHandler((request, response, ex) -> problems.write(
                                response,
                                ex instanceof CsrfException ? ErrorCode.CSRF_REJECTED : ErrorCode.ACCESS_DENIED)))
                .addFilterAfter(
                        new SessionAuthenticationFilter(authenticator, cookies), SecurityContextHolderFilter.class)
                .addFilterBefore(new TenantScopeFilter(), AuthorizationFilter.class);
        return http.build();
    }

    /** Health and metrics answer on the management port only, which is never published. Everything else is closed. */
    @Bean
    @Order(20)
    SecurityFilterChain fallbackChain(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests.requestMatchers("/actuator/**", "/error")
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .build();
    }
}
