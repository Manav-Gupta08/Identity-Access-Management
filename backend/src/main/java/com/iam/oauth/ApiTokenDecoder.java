package com.iam.oauth;

import com.iam.common.config.IamProperties;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

/** Accepts only tokens issued by us and meant for the management API; ID tokens and application tokens fail here. */
@Component
public class ApiTokenDecoder {

    private final NimbusJwtDecoder decoder;

    ApiTokenDecoder(SigningKeys keys, IamProperties properties) {
        this.decoder = NimbusJwtDecoder.withJwkSource(keys).build();
        this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.publicUrl().toString()),
                new JwtAudienceValidator(TokenClaims.PlatformScopes.AUDIENCE)));
    }

    public Jwt decode(String token) {
        return decoder.decode(token);
    }
}
