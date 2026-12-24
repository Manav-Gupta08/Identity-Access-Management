package com.iam.mfa;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.SelfService;
import com.iam.common.security.CurrentAccess;
import com.iam.common.security.RequiredAction;
import com.iam.common.web.RateLimiter;
import com.iam.membership.MemberService;
import com.iam.mfa.FactorService.Enrolled;
import com.iam.session.SessionCookies;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Adding or removing a factor needs a recently proved credential, so an unattended browser is not enough to take over
 * an account. During mandatory enrollment the person has just signed in, which satisfies the check.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Multi-factor authentication")
class FactorController {

    private static final int ATTEMPTS_PER_MINUTE = 10;

    private final FactorService factors;
    private final MemberService members;
    private final SessionCookies cookies;
    private final RateLimiter rateLimiter;

    FactorController(FactorService factors, MemberService members, SessionCookies cookies, RateLimiter rateLimiter) {
        this.factors = factors;
        this.members = members;
        this.cookies = cookies;
        this.rateLimiter = rateLimiter;
    }

    record Confirm(
            @NotNull @Pattern(regexp = "\\d{6}", message = "must be 6 digits")
            String code) {}

    record RegisterPasskey(
            @NotBlank @Size(max = 80) String label, @NotNull JsonNode credential) {}

    record Codes(List<String> recoveryCodes) {}

    @GetMapping("/me/mfa")
    @SelfService(allowedDuring = {RequiredAction.ENROLL_MFA, RequiredAction.CHANGE_PASSWORD})
    FactorService.Overview overview() {
        return factors.overview(CurrentAccess.requireUser().actorId());
    }

    @PostMapping("/me/mfa/totp")
    @SelfService(stepUp = true, allowedDuring = RequiredAction.ENROLL_MFA)
    TotpService.Enrollment beginTotp() {
        return factors.beginTotp();
    }

    @PostMapping("/me/mfa/totp/confirm")
    @SelfService(stepUp = true, allowedDuring = RequiredAction.ENROLL_MFA)
    Codes confirmTotp(@Valid @RequestBody Confirm request, HttpServletResponse response) {
        limit();
        return finish(factors.confirmTotp(request.code()), response);
    }

    @DeleteMapping("/me/mfa/totp")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService(stepUp = true)
    void removeTotp() {
        factors.removeTotp();
    }

    @PostMapping("/me/mfa/recovery-codes")
    @SelfService(stepUp = true)
    Codes regenerateRecoveryCodes() {
        return new Codes(factors.regenerateRecoveryCodes());
    }

    @PostMapping("/me/mfa/passkeys/options")
    @SelfService(stepUp = true, allowedDuring = RequiredAction.ENROLL_MFA)
    JsonNode beginPasskey() {
        return factors.beginPasskey();
    }

    @PostMapping("/me/mfa/passkeys")
    @ResponseStatus(HttpStatus.CREATED)
    @SelfService(stepUp = true, allowedDuring = RequiredAction.ENROLL_MFA)
    Codes registerPasskey(@Valid @RequestBody RegisterPasskey request, HttpServletResponse response) {
        limit();
        return finish(factors.registerPasskey(request.label(), request.credential()), response);
    }

    @DeleteMapping("/me/mfa/passkeys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService(stepUp = true)
    void removePasskey(@PathVariable UUID id) {
        factors.removePasskey(id);
    }

    @DeleteMapping("/users/{id}/mfa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(value = Permissions.USERS_UPDATE, stepUp = true)
    void reset(@PathVariable UUID id) {
        members.manageable(id);
        factors.resetByAdministrator(id);
    }

    private Codes finish(Enrolled enrolled, HttpServletResponse response) {
        cookies.write(response, enrolled.session());
        return new Codes(enrolled.recoveryCodes());
    }

    private void limit() {
        rateLimiter.check("factor-confirm", CurrentAccess.requireUser().actorId(), ATTEMPTS_PER_MINUTE);
    }
}
