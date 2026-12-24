package com.iam.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** An organization's security settings. Defaults follow current NIST guidance: length over composition rules. */
@Entity
@Table(name = "security_policies")
public class SecurityPolicy {

    @Id
    @Column(name = "organization_id")
    private UUID organizationId;

    private int passwordMinLength = 12;
    private int passwordHistoryCount = 5;
    private Integer passwordMaxAgeDays;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> passwordBlocklist = List.of();

    @Enumerated(EnumType.STRING)
    private MfaRequirement mfaRequirement = MfaRequirement.OPTIONAL;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> allowedAuthMethods = List.of("PASSWORD", "PASSKEY");

    private int sessionLifetimeMinutes = 720;
    private int idleTimeoutMinutes = 60;
    private int maxFailedLogins = 5;
    private int lockoutMinutes = 15;
    private int stepUpWindowMinutes = 10;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> allowedScopes = List.of("openid", "profile", "email", "roles", "offline_access");

    private boolean selfRegistrationEnabled;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> allowedEmailDomains = List.of();

    private int invitationExpiryHours = 72;
    private Integer inactiveUserSuspendDays;
    private int auditRetentionDays = 365;
    private Instant updatedAt = Instant.now();

    @Version
    private Long version;

    protected SecurityPolicy() {}

    public SecurityPolicy(UUID organizationId) {
        this.organizationId = organizationId;
    }

    void apply(SecurityPolicySettings settings) {
        passwordMinLength = settings.passwordMinLength();
        passwordHistoryCount = settings.passwordHistoryCount();
        passwordMaxAgeDays = settings.passwordMaxAgeDays();
        passwordBlocklist = List.copyOf(settings.passwordBlocklist());
        mfaRequirement = settings.mfaRequirement();
        allowedAuthMethods = List.copyOf(settings.allowedAuthMethods());
        sessionLifetimeMinutes = settings.sessionLifetimeMinutes();
        idleTimeoutMinutes = settings.idleTimeoutMinutes();
        maxFailedLogins = settings.maxFailedLogins();
        lockoutMinutes = settings.lockoutMinutes();
        stepUpWindowMinutes = settings.stepUpWindowMinutes();
        allowedScopes = List.copyOf(settings.allowedScopes());
        selfRegistrationEnabled = settings.selfRegistrationEnabled();
        allowedEmailDomains = List.copyOf(settings.allowedEmailDomains());
        invitationExpiryHours = settings.invitationExpiryHours();
        inactiveUserSuspendDays = settings.inactiveUserSuspendDays();
        auditRetentionDays = settings.auditRetentionDays();
    }

    SecurityPolicySettings settings() {
        return new SecurityPolicySettings(
                passwordMinLength,
                passwordHistoryCount,
                passwordMaxAgeDays,
                passwordBlocklist,
                mfaRequirement,
                allowedAuthMethods,
                sessionLifetimeMinutes,
                idleTimeoutMinutes,
                maxFailedLogins,
                lockoutMinutes,
                stepUpWindowMinutes,
                allowedScopes,
                selfRegistrationEnabled,
                allowedEmailDomains,
                invitationExpiryHours,
                inactiveUserSuspendDays,
                auditRetentionDays,
                version);
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public MfaRequirement getMfaRequirement() {
        return mfaRequirement;
    }

    public boolean allowsMethod(String method) {
        return allowedAuthMethods.contains(method);
    }

    public Duration sessionLifetime() {
        return Duration.ofMinutes(sessionLifetimeMinutes);
    }

    public Duration idleTimeout() {
        return Duration.ofMinutes(idleTimeoutMinutes);
    }

    public Duration invitationLifetime() {
        return Duration.ofHours(invitationExpiryHours);
    }

    public Integer getPasswordMaxAgeDays() {
        return passwordMaxAgeDays;
    }

    public List<String> getAllowedScopes() {
        return allowedScopes;
    }

    public boolean isSelfRegistrationEnabled() {
        return selfRegistrationEnabled;
    }

    /** An empty list places no restriction. */
    public boolean acceptsEmail(String email) {
        return allowedEmailDomains.isEmpty()
                || allowedEmailDomains.contains(email.substring(email.lastIndexOf('@') + 1));
    }
}
