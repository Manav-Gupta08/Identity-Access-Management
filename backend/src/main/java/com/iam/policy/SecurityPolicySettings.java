package com.iam.policy;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** The editable form of a security policy. {@code version} guards against overwriting someone else's change. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record SecurityPolicySettings(
        @Min(8) @Max(64) int passwordMinLength,
        @Min(0) @Max(24) int passwordHistoryCount,
        @Min(30) @Max(730) Integer passwordMaxAgeDays,
        @NotNull @Size(max = 500) List<@Size(min = 3, max = 64) String> passwordBlocklist,
        @NotNull MfaRequirement mfaRequirement,
        @NotEmpty List<@Pattern(regexp = "PASSWORD|PASSKEY") String> allowedAuthMethods,
        @Min(15) @Max(43_200) int sessionLifetimeMinutes,
        @Min(5) @Max(43_200) int idleTimeoutMinutes,
        @Min(3) @Max(20) int maxFailedLogins,
        @Min(1) @Max(1_440) int lockoutMinutes,
        @Min(1) @Max(60) int stepUpWindowMinutes,
        @NotEmpty @Size(max = 100) List<@Pattern(regexp = "[a-z][a-z0-9_.-]{1,99}") String> allowedScopes,
        boolean selfRegistrationEnabled,

        @NotNull @Size(max = 100)
        List<
                        @Pattern(
                                regexp = "([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}",
                                message = "must be a lowercase domain such as example.com")
                        String>
                allowedEmailDomains,

        @Min(1) @Max(720) int invitationExpiryHours,
        @Min(14) @Max(730) Integer inactiveUserSuspendDays,
        @Min(30) @Max(3_650) int auditRetentionDays,
        @NotNull Long version) {}
