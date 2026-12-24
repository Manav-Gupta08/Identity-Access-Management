package com.iam.mfa;

import com.iam.common.config.IamProperties;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.web.EphemeralStore;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.web.webauthn.api.AttestationConveyancePreference;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialDescriptor;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialParameters;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebAuthn ceremonies. Verification is done by WebAuthn4J through Spring Security; this class owns the challenges.
 *
 * <p>User verification is mandatory, not merely preferred: a passkey here stands in for password and second factor
 * together, which only holds if the authenticator checked a PIN or biometric.
 */
@Component
public class PasskeyService {

    private static final Logger log = LoggerFactory.getLogger(PasskeyService.class);
    private static final Duration TIMEOUT = Duration.ofMinutes(5);
    private static final String REGISTRATION = "passkey-registration";
    private static final String ASSERTION = "passkey-assertion";

    private final PasskeyStore store;
    private final EphemeralStore ephemeral;
    private final PublicKeyCredentialRpEntity relyingParty;
    private final Webauthn4JRelyingPartyOperations operations;
    private final JsonMapper webauthnJson =
            JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();

    PasskeyService(PasskeyStore store, EphemeralStore ephemeral, IamProperties properties) {
        this.store = store;
        this.ephemeral = ephemeral;
        this.relyingParty = PublicKeyCredentialRpEntity.builder()
                .id(properties.publicUrl().getHost())
                .name("Identity and Access Management")
                .build();
        this.operations = new Webauthn4JRelyingPartyOperations(
                store, store, relyingParty, Set.of(properties.publicUrl().toString()));
    }

    private record Challenge(String value) {}

    /** @param flowId ties the challenge to whoever asked for it: a session or a sign-in attempt */
    JsonNode registrationOptions(String flowId, UUID userId) {
        Bytes challenge = Bytes.random();
        ephemeral.put(REGISTRATION, flowId, new Challenge(challenge.toBase64UrlString()), TIMEOUT);
        return webauthnJson.valueToTree(creationOptions(challenge, userId));
    }

    void register(String flowId, UUID userId, String label, JsonNode credential) {
        Challenge challenge = ephemeral
                .take(REGISTRATION, flowId, Challenge.class)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CODE, "This request has expired. Try again"));
        try {
            PublicKeyCredential<AuthenticatorAttestationResponse> parsed = webauthnJson.readValue(
                    webauthnJson.treeAsTokens(credential),
                    new TypeReference<PublicKeyCredential<AuthenticatorAttestationResponse>>() {});
            operations.registerCredential(new ImmutableRelyingPartyRegistrationRequest(
                    creationOptions(Bytes.fromBase64(challenge.value()), userId),
                    new RelyingPartyPublicKey(parsed, label)));
        } catch (RuntimeException ex) {
            // WebAuthn4J signals each failed check with its own unchecked exception.
            throw rejected(ex);
        }
    }

    /** @param userId limits the request to that person's passkeys, or null to let any passkey answer */
    public JsonNode assertionOptions(String flowId, UUID userId) {
        Bytes challenge = Bytes.random();
        ephemeral.put(ASSERTION, flowId, new Challenge(challenge.toBase64UrlString()), TIMEOUT);
        return webauthnJson.valueToTree(requestOptions(challenge, userId));
    }

    /**
     * Verifies a passkey response.
     *
     * @param expectedUserId the person who must own the passkey, or null when the passkey itself identifies them
     * @return the verified user, or empty if verification failed for any reason
     */
    public Optional<UUID> verify(String flowId, UUID expectedUserId, JsonNode credential) {
        Optional<Challenge> challenge = ephemeral.take(ASSERTION, flowId, Challenge.class);
        if (challenge.isEmpty() || credential == null) {
            return Optional.empty();
        }
        try {
            PublicKeyCredential<AuthenticatorAssertionResponse> parsed = webauthnJson.readValue(
                    webauthnJson.treeAsTokens(credential),
                    new TypeReference<PublicKeyCredential<AuthenticatorAssertionResponse>>() {});
            PublicKeyCredentialUserEntity user = operations.authenticate(new RelyingPartyAuthenticationRequest(
                    requestOptions(Bytes.fromBase64(challenge.get().value()), expectedUserId), parsed));
            UUID userId = PasskeyStore.userId(user.getId());
            return expectedUserId == null || expectedUserId.equals(userId) ? Optional.of(userId) : Optional.empty();
        } catch (RuntimeException ex) {
            log.info("Passkey assertion rejected: {}", ex.toString());
            return Optional.empty();
        }
    }

    private PublicKeyCredentialCreationOptions creationOptions(Bytes challenge, UUID userId) {
        return PublicKeyCredentialCreationOptions.builder()
                .rp(relyingParty)
                .user(store.findById(PasskeyStore.handle(userId)))
                .challenge(challenge)
                .pubKeyCredParams(
                        PublicKeyCredentialParameters.EdDSA,
                        PublicKeyCredentialParameters.ES256,
                        PublicKeyCredentialParameters.RS256)
                .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                        .userVerification(UserVerificationRequirement.REQUIRED)
                        .residentKey(ResidentKeyRequirement.REQUIRED)
                        .build())
                .attestation(AttestationConveyancePreference.NONE)
                .excludeCredentials(descriptors(userId))
                .timeout(TIMEOUT)
                .build();
    }

    private PublicKeyCredentialRequestOptions requestOptions(Bytes challenge, UUID userId) {
        return PublicKeyCredentialRequestOptions.builder()
                .rpId(relyingParty.getId())
                .challenge(challenge)
                .allowCredentials(userId == null ? List.of() : descriptors(userId))
                .userVerification(UserVerificationRequirement.REQUIRED)
                .timeout(TIMEOUT)
                .build();
    }

    private List<PublicKeyCredentialDescriptor> descriptors(UUID userId) {
        return store.findByUserId(PasskeyStore.handle(userId)).stream()
                .map(PasskeyService::descriptor)
                .toList();
    }

    private static PublicKeyCredentialDescriptor descriptor(CredentialRecord credential) {
        return PublicKeyCredentialDescriptor.builder()
                .id(credential.getCredentialId())
                .transports(credential.getTransports())
                .build();
    }

    private static ApiException rejected(RuntimeException ex) {
        log.info("Passkey registration rejected: {}", ex.toString());
        return new ApiException(ErrorCode.INVALID_CODE, "The passkey could not be verified");
    }
}
