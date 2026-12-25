package com.iam.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * Covers everything the API and the authorization server do not: the console, whose files are the same for everyone,
 * and health and metrics, which answer on the management port only. Anything but a plain read is refused.
 */
@Configuration
class ConsoleSecurityConfig {

    private static final String CONTENT_POLICY = "default-src 'none'; script-src 'self'; style-src 'self';"
            + " img-src 'self' data:; font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none';"
            + " frame-ancestors 'none'";
    private static final String FORMS_STAY_HERE = "; form-action 'self'";
    private static final String CONSENT_PAGE = "/consent";
    private static final String BROWSER_FEATURES = "camera=(), geolocation=(), microphone=(),"
            + " publickey-credentials-create=(self), publickey-credentials-get=(self)";

    @Bean
    @Order(20)
    SecurityFilterChain consoleChain(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .headers(headers -> headers.addHeaderWriter(ConsoleSecurityConfig::writeContentPolicy)
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .crossOriginOpenerPolicy(opener -> opener.policy(CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .permissionsPolicyHeader(features -> features.policy(BROWSER_FEATURES)))
                .authorizeHttpRequests(requests -> requests.requestMatchers("/error")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET)
                        .permitAll()
                        .requestMatchers(HttpMethod.HEAD)
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .build();
    }

    /**
     * Approving consent posts a form whose response redirects to the application, and browsers apply form-action to
     * that redirect. Only the consent page may therefore submit a form elsewhere.
     */
    private static void writeContentPolicy(HttpServletRequest request, HttpServletResponse response) {
        boolean consent = CONSENT_PAGE.equals(request.getRequestURI());
        response.setHeader("Content-Security-Policy", consent ? CONTENT_POLICY : CONTENT_POLICY + FORMS_STAY_HERE);
    }
}
