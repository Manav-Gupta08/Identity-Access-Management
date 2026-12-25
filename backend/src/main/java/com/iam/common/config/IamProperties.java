package com.iam.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Deployment settings.
 *
 * @param publicUrl origin users and clients reach the platform on; also the OIDC issuer and the WebAuthn origin
 */
@Validated
@ConfigurationProperties("iam")
public record IamProperties(
        @NotNull URI publicUrl,
        @NotNull @Valid Crypto crypto,
        @DefaultValue @Valid SigningKeys signingKeys,
        @DefaultValue @Valid Registration registration,
        @DefaultValue @Valid Bootstrap bootstrap,
        @NotNull @Valid Mail mail,
        @DefaultValue @Valid RateLimits rateLimits) {

    public IamProperties {
        if (publicUrl != null && publicUrl.toString().endsWith("/")) {
            publicUrl = URI.create(publicUrl.toString().replaceAll("/+$", ""));
        }
    }

    /** Cookies are limited to encrypted connections wherever the platform is reached through one. */
    public boolean secureCookies() {
        return "https".equalsIgnoreCase(publicUrl.getScheme());
    }

    /**
     * @param encryptionKey Base64 256-bit key that encrypts TOTP secrets and signing keys at rest
     * @param previousEncryptionKey the key being replaced, still accepted for reading until everything is encrypted anew
     * @param hmacKey Base64 key of at least 256 bits that authenticates low-entropy values such as recovery codes
     */
    public record Crypto(
            @NotBlank String encryptionKey,
            @DefaultValue("") String previousEncryptionKey,
            @NotBlank String hmacKey) {

        @Override
        public String toString() {
            return "Crypto[redacted]";
        }
    }

    /**
     * @param rotationInterval age at which a new signing key takes over
     * @param overlap how long a replaced key stays published, which must exceed the longest token lifetime
     */
    public record SigningKeys(
            @DefaultValue("30d") Duration rotationInterval,
            @DefaultValue("2d") Duration overlap) {}

    /** @param organizationsEnabled whether anyone can sign up and create an organization */
    public record Registration(@DefaultValue("true") boolean organizationsEnabled) {}

    /**
     * Creates the first organization on an empty installation, which is the only way in when registration is off. The
     * owner receives an activation email and chooses a password there.
     */
    public record Bootstrap(
            @DefaultValue("") String ownerEmail,
            @DefaultValue("Administrator") String ownerName,
            @DefaultValue("Default organization") String organizationName,
            @DefaultValue("default") String organizationSlug) {}

    public record Mail(@NotBlank @Email String from) {}

    /** Requests allowed per minute and source address, or per account where noted. */
    public record RateLimits(
            @DefaultValue("30") int loginPerIp,
            @DefaultValue("10") int loginPerAccount,
            @DefaultValue("10") int recoveryPerIp,
            @DefaultValue("5") int emailPerAddress,
            @DefaultValue("600") int tokenPerIp) {}
}
