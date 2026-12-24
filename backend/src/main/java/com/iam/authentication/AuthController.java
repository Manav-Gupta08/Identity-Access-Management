package com.iam.authentication;

import com.iam.audit.AuthenticationEventService;
import com.iam.audit.AuthenticationEventType;
import com.iam.authentication.LoginOutcome.ChallengeRequired;
import com.iam.authentication.LoginOutcome.Completed;
import com.iam.authentication.LoginService.ChallengeWithOptions;
import com.iam.authorization.PublicEndpoint;
import com.iam.authorization.SelfService;
import com.iam.common.security.AccessContext;
import com.iam.common.security.AuthMethod;
import com.iam.common.security.CurrentAccess;
import com.iam.common.security.RequiredAction;
import com.iam.membership.MembershipService;
import com.iam.session.IssuedSession;
import com.iam.session.RevocationReason;
import com.iam.session.SessionCookies;
import com.iam.session.SessionService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
class AuthController {

    private final LoginService login;
    private final StepUpService stepUp;
    private final RegistrationService registration;
    private final MembershipService memberships;
    private final SessionService sessions;
    private final AuthenticationEventService events;
    private final SessionCookies sessionCookies;
    private final AttemptCookie attemptCookie;

    AuthController(
            LoginService login,
            StepUpService stepUp,
            RegistrationService registration,
            MembershipService memberships,
            SessionService sessions,
            AuthenticationEventService events,
            SessionCookies sessionCookies,
            AttemptCookie attemptCookie) {
        this.login = login;
        this.stepUp = stepUp;
        this.registration = registration;
        this.memberships = memberships;
        this.sessions = sessions;
        this.events = events;
        this.sessionCookies = sessionCookies;
        this.attemptCookie = attemptCookie;
    }

    record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 256) String password,
            @Size(max = 63) String organization) {}

    /** @param methods set only when a second factor is needed */
    record LoginResponse(String status, Set<AuthMethod> methods) {
        static final LoginResponse AUTHENTICATED = new LoginResponse("AUTHENTICATED", null);
    }

    record CodeRequest(
            @NotNull AuthMethod method,
            @NotBlank @Size(max = 256) String value) {}

    record PasskeyRequest(
            @NotNull JsonNode credential, @Size(max = 63) String organization) {}

    record SwitchRequest(@NotBlank @Size(max = 63) String organization) {}

    record StepUpMethods(Set<AuthMethod> methods) {}

    record UserSummary(UUID id, String email, String displayName) {}

    record OrganizationSummary(UUID id, String name, String slug) {}

    /** What the web app needs to render itself. Permissions here only drive the UI; the server decides again. */
    record SessionResponse(
            boolean authenticated,
            boolean registrationEnabled,
            UUID sessionId,
            UserSummary user,
            OrganizationSummary organization,
            List<OrganizationSummary> organizations,
            Set<String> roles,
            Set<String> permissions,
            Integer assuranceLevel,
            Set<RequiredAction> requiredActions,
            Instant stepUpValidUntil) {}

    @GetMapping("/session")
    @PublicEndpoint
    SessionResponse session() {
        return CurrentAccess.find()
                .filter(AccessContext::isUser)
                .map(this::describe)
                .orElseGet(() -> new SessionResponse(
                        false,
                        registration.organizationsEnabled(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    private SessionResponse describe(AccessContext access) {
        List<OrganizationSummary> organizations = memberships.affiliations(access.actorId()).stream()
                .map(a -> new OrganizationSummary(a.organizationId(), a.name(), a.slug()))
                .toList();
        return new SessionResponse(
                true,
                registration.organizationsEnabled(),
                access.sessionId(),
                new UserSummary(access.actorId(), access.actorLabel(), access.displayName()),
                organizations.stream()
                        .filter(o -> o.id().equals(access.organizationId()))
                        .findFirst()
                        .orElseThrow(),
                organizations,
                new TreeSet<>(access.roles()),
                new TreeSet<>(access.permissions()),
                access.assuranceLevel(),
                access.requiredActions(),
                access.reauthenticatedAt().plus(access.stepUpWindow()));
    }

    @PostMapping("/login")
    @PublicEndpoint
    LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        return switch (login.loginWithPassword(request.email(), request.password(), request.organization())) {
            case Completed completed -> finish(completed, response);
            case ChallengeRequired challenge -> {
                attemptCookie.write(response, challenge.attemptToken());
                yield new LoginResponse("CHALLENGE_REQUIRED", challenge.methods());
            }
        };
    }

    @PostMapping("/login/code")
    @PublicEndpoint
    LoginResponse loginWithCode(
            @Valid @RequestBody CodeRequest body, HttpServletRequest request, HttpServletResponse response) {
        return finish(login.completeWithCode(attemptCookie.read(request), body.method(), body.value()), response);
    }

    @PostMapping("/login/passkey-challenge/options")
    @PublicEndpoint
    JsonNode passkeyChallengeOptions(HttpServletRequest request) {
        return login.passkeyChallenge(attemptCookie.read(request));
    }

    @PostMapping("/login/passkey-challenge")
    @PublicEndpoint
    LoginResponse loginWithPasskeyChallenge(
            @Valid @RequestBody PasskeyRequest body, HttpServletRequest request, HttpServletResponse response) {
        return finish(login.completeWithPasskey(attemptCookie.read(request), body.credential()), response);
    }

    @PostMapping("/login/passkey/options")
    @PublicEndpoint
    JsonNode passwordlessOptions(HttpServletResponse response) {
        ChallengeWithOptions challenge = login.beginPasswordless();
        attemptCookie.write(response, challenge.attemptToken());
        return challenge.options();
    }

    @PostMapping("/login/passkey")
    @PublicEndpoint
    LoginResponse passwordless(
            @Valid @RequestBody PasskeyRequest body, HttpServletRequest request, HttpServletResponse response) {
        return finish(
                login.completePasswordless(attemptCookie.read(request), body.credential(), body.organization()),
                response);
    }

    @PostMapping("/switch-organization")
    @SelfService(allowedDuring = {RequiredAction.ENROLL_MFA, RequiredAction.CHANGE_PASSWORD})
    LoginResponse switchOrganization(@Valid @RequestBody SwitchRequest request, HttpServletResponse response) {
        AccessContext access = CurrentAccess.requireUser();
        Completed completed = login.switchOrganization(access.actorId(), request.organization(), access.authMethods());
        sessions.revokeOwn(access.actorId(), access.sessionId(), RevocationReason.ORGANIZATION_SWITCHED);
        return finish(completed, response);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PublicEndpoint
    void logout(HttpServletResponse response) {
        CurrentAccess.find().filter(AccessContext::isUser).ifPresent(access -> {
            sessions.revokeOwn(access.actorId(), access.sessionId(), RevocationReason.LOGOUT);
            events.succeeded(
                    AuthenticationEventType.LOGOUT,
                    access.organizationId(),
                    access.actorId(),
                    access.sessionId(),
                    null);
        });
        sessionCookies.clear(response);
    }

    @GetMapping("/step-up")
    @SelfService(allowedDuring = {RequiredAction.ENROLL_MFA, RequiredAction.CHANGE_PASSWORD})
    StepUpMethods stepUpMethods() {
        return new StepUpMethods(stepUp.methods());
    }

    @PostMapping("/step-up")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService(allowedDuring = {RequiredAction.ENROLL_MFA, RequiredAction.CHANGE_PASSWORD})
    void stepUp(@Valid @RequestBody CodeRequest request, HttpServletResponse response) {
        sessionCookies.write(response, stepUp.confirm(request.method(), request.value()));
    }

    @PostMapping("/step-up/passkey/options")
    @SelfService(allowedDuring = {RequiredAction.ENROLL_MFA, RequiredAction.CHANGE_PASSWORD})
    JsonNode stepUpPasskeyOptions() {
        return stepUp.passkeyOptions();
    }

    @PostMapping("/step-up/passkey")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService(allowedDuring = {RequiredAction.ENROLL_MFA, RequiredAction.CHANGE_PASSWORD})
    void stepUpPasskey(@Valid @RequestBody PasskeyRequest request, HttpServletResponse response) {
        sessionCookies.write(response, stepUp.confirmPasskey(request.credential()));
    }

    private LoginResponse finish(Completed completed, HttpServletResponse response) {
        IssuedSession session = completed.session();
        attemptCookie.clear(response);
        sessionCookies.write(response, session);
        return LoginResponse.AUTHENTICATED;
    }
}
