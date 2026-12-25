package com.iam.identity;

import com.iam.authorization.SelfService;
import com.iam.common.error.ApiException;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.security.RequiredAction;
import com.iam.common.web.RateLimiter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "My account")
class ProfileController {

    private static final int PASSWORD_ATTEMPTS_PER_MINUTE = 5;
    private static final int EMAIL_CHANGES_PER_MINUTE = 3;

    private final AccountService accounts;
    private final EmailChange emailChange;
    private final RateLimiter rateLimiter;

    ProfileController(AccountService accounts, EmailChange emailChange, RateLimiter rateLimiter) {
        this.accounts = accounts;
        this.emailChange = emailChange;
        this.rateLimiter = rateLimiter;
    }

    record Profile(
            UUID id,
            String email,
            String displayName,
            String jobTitle,
            String department,
            boolean mfaEnabled,
            Instant passwordChangedAt,
            Instant createdAt) {

        static Profile of(UserAccount account, AccessContext access) {
            return new Profile(
                    account.getId(),
                    account.getEmail(),
                    account.getDisplayName(),
                    access.jobTitle(),
                    access.department(),
                    account.isMfaEnabled(),
                    account.getPasswordChangedAt(),
                    account.getCreatedAt());
        }
    }

    record UpdateProfile(@NotBlank @Size(max = 120) String displayName) {}

    record ChangeEmail(@NotBlank @Email @Size(max = 254) String email) {}

    record ChangePassword(
            @NotBlank @Size(max = 256) String currentPassword,
            @NotBlank @Size(max = 256) String newPassword) {}

    @GetMapping
    @SelfService
    Profile get() {
        AccessContext access = CurrentAccess.requireUser();
        return Profile.of(
                accounts.findById(access.actorId()).orElseThrow(() -> ApiException.notFound("Account")), access);
    }

    @PatchMapping
    @SelfService
    Profile update(@Valid @RequestBody UpdateProfile request) {
        return Profile.of(accounts.rename(request.displayName()), CurrentAccess.requireUser());
    }

    /** The change takes effect once the link mailed to the new address is followed. */
    @PostMapping("/email")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @SelfService(stepUp = true)
    void changeEmail(@Valid @RequestBody ChangeEmail request) {
        rateLimiter.check("email-change", CurrentAccess.requireUser().actorId(), EMAIL_CHANGES_PER_MINUTE);
        emailChange.request(request.email());
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService(allowedDuring = RequiredAction.CHANGE_PASSWORD)
    void changePassword(@Valid @RequestBody ChangePassword request) {
        rateLimiter.check("password-change", CurrentAccess.requireUser().actorId(), PASSWORD_ATTEMPTS_PER_MINUTE);
        accounts.changePassword(request.currentPassword(), request.newPassword());
    }
}
