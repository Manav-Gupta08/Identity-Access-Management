package com.iam.authentication;

import com.iam.authentication.RegistrationService.Applicant;
import com.iam.authentication.RegistrationService.InvitationPreview;
import com.iam.authentication.RegistrationService.LoginInfo;
import com.iam.authorization.PublicEndpoint;
import com.iam.authorization.SelfService;
import com.iam.common.config.IamProperties;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.RateLimiter;
import com.iam.common.web.RequestMetadata;
import com.iam.identity.AccountService;
import com.iam.identity.UserAccount;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Registration, invitations, email verification and password recovery. Tokens arrive in bodies, never in URLs. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Account access")
class AccountAccessController {

    private static final String SLUG = "[a-z0-9][a-z0-9-]{1,61}[a-z0-9]";
    private static final String SLUG_MESSAGE = "must be 3 to 63 lowercase letters, digits or hyphens";

    private final RegistrationService registration;
    private final AccountService accounts;
    private final RateLimiter rateLimiter;
    private final IamProperties.RateLimits limits;

    AccountAccessController(
            RegistrationService registration,
            AccountService accounts,
            RateLimiter rateLimiter,
            IamProperties properties) {
        this.registration = registration;
        this.accounts = accounts;
        this.rateLimiter = rateLimiter;
        this.limits = properties.rateLimits();
    }

    record RegisterOrganization(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Size(max = 256) String password,
            @NotBlank @Size(max = 120) String organizationName,

            @NotNull @Pattern(regexp = SLUG, message = SLUG_MESSAGE)
            String organizationSlug) {}

    record RegisterMember(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String displayName,
            @NotBlank @Size(max = 256) String password,

            @NotNull @Pattern(regexp = SLUG, message = SLUG_MESSAGE)
            String organizationSlug) {}

    record CreateOrganization(
            @NotBlank @Size(max = 120) String name,

            @NotNull @Pattern(regexp = SLUG, message = SLUG_MESSAGE)
            String slug) {}

    record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {}

    record TokenRequest(@NotBlank @Size(max = 128) String token) {}

    record ResetPassword(
            @NotBlank @Size(max = 128) String token,
            @NotBlank @Size(max = 256) String password) {}

    record AcceptInvitation(
            @NotBlank @Size(max = 128) String token,
            @Size(max = 120) String displayName,
            @NotBlank @Size(max = 256) String password) {}

    @GetMapping("/organizations/{slug}")
    @PublicEndpoint
    LoginInfo organization(@PathVariable String slug) {
        limitSource();
        return registration.loginInfo(slug);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PublicEndpoint
    void registerOrganization(@Valid @RequestBody RegisterOrganization request) {
        limitSource();
        limitAddress(request.email());
        registration.registerOrganization(
                new Applicant(request.email(), request.displayName(), request.password()),
                request.organizationName(),
                request.organizationSlug());
    }

    @PostMapping("/register/member")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PublicEndpoint
    void registerMember(@Valid @RequestBody RegisterMember request) {
        limitSource();
        limitAddress(request.email());
        registration.registerMember(
                new Applicant(request.email(), request.displayName(), request.password()), request.organizationSlug());
    }

    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    @SelfService(stepUp = true)
    void createOrganization(@Valid @RequestBody CreateOrganization request) {
        registration.createOrganization(CurrentAccess.requireUser(), request.name(), request.slug());
    }

    @PostMapping("/invitations/preview")
    @PublicEndpoint
    InvitationPreview previewInvitation(@Valid @RequestBody TokenRequest request) {
        limitSource();
        return registration.previewInvitation(request.token());
    }

    @PostMapping("/invitations/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PublicEndpoint
    void acceptInvitation(@Valid @RequestBody AcceptInvitation request) {
        limitSource();
        rateLimiter.check("invitation", request.token(), limits.emailPerAddress());
        registration.acceptInvitation(request.token(), request.displayName(), request.password());
    }

    @PostMapping("/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PublicEndpoint
    void verifyEmail(@Valid @RequestBody TokenRequest request) {
        limitSource();
        accounts.verifyEmail(request.token());
    }

    @PostMapping("/email/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PublicEndpoint
    void resendVerification(@Valid @RequestBody EmailRequest request) {
        limitSource();
        limitAddress(request.email());
        accounts.resendVerification(request.email());
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PublicEndpoint
    void forgotPassword(@Valid @RequestBody EmailRequest request) {
        limitSource();
        limitAddress(request.email());
        accounts.requestPasswordReset(request.email());
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PublicEndpoint
    void resetPassword(@Valid @RequestBody ResetPassword request) {
        limitSource();
        accounts.resetPassword(request.token(), request.password());
    }

    private void limitSource() {
        rateLimiter.check("recovery-ip", RequestMetadata.current().ipAddress(), limits.recoveryPerIp());
    }

    private void limitAddress(String email) {
        rateLimiter.check("email-address", UserAccount.normalizeEmail(email), limits.emailPerAddress());
    }
}
