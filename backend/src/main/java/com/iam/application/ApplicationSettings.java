package com.iam.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The editable part of an application.
 *
 * @param assignmentRequired whether only members holding one of its roles may use it
 * @param requiredAssuranceLevel 2 demands a second factor or passkey
 * @param allowedAuthMethods limits how users may have signed in; empty means any way
 */
public record ApplicationSettings(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 500) String description,

        @Size(max = 2048) @Pattern(regexp = "^$|https?://[^\\s]+", message = "must be an http or https address")
        String launchUrl,

        @Size(max = 255) @Pattern(regexp = "^$|[^\\s\"<>\\\\]+", message = "must not contain spaces or quotes")
        String audience,

        boolean assignmentRequired,
        @Min(1) @Max(2) int requiredAssuranceLevel,

        @NotNull @Size(max = 4)
        List<@Pattern(regexp = "PASSWORD|TOTP|RECOVERY_CODE|PASSKEY") String> allowedAuthMethods) {}
