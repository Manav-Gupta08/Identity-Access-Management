package com.iam.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The editable part of an OAuth client. Its type and grants follow from the application and are not negotiable. */
public record ClientSettings(
        @NotBlank @Size(max = 120) String name,

        @NotNull @Pattern(regexp = "client_secret_basic|client_secret_post|none")
        String authMethod,

        @NotNull @Size(max = 100) List<@NotBlank @Size(max = 100) String> scopes,
        @NotNull @Size(max = 20) List<@NotBlank @Size(max = 2048) String> redirectUris,
        @NotNull @Size(max = 20) List<@NotBlank @Size(max = 2048) String> postLogoutRedirectUris,
        boolean requireConsent,
        @Min(60) @Max(3_600) int accessTokenTtlSeconds,
        @Min(300) @Max(2_592_000) int refreshTokenTtlSeconds) {}
