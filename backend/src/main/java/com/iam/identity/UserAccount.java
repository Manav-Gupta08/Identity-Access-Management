package com.iam.identity;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import org.hibernate.annotations.DynamicUpdate;

/**
 * A person's global identity. The ID never changes and is the only key other data refers to; the email address is
 * just a way to find it. What the person may do lives on their memberships, not here.
 */
@Entity
@Table(name = "users")
@DynamicUpdate
public class UserAccount extends VersionedEntity {

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status = AccountStatus.PENDING_VERIFICATION;

    private String passwordHash;
    private Instant passwordChangedAt;
    private Instant emailVerifiedAt;

    /** Maintained by atomic SQL in {@link LoginThrottle}; read-only here. */
    @Column(insertable = false, updatable = false)
    private Instant lockedUntil;

    @Column(insertable = false, updatable = false)
    private boolean mfaEnabled;

    protected UserAccount() {}

    public UserAccount(String email, String displayName) {
        super(Ids.next());
        this.email = normalizeEmail(email);
        this.displayName = displayName.trim();
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    void rename(String name) {
        this.displayName = name.trim();
    }

    void changePassword(String hash, Instant now) {
        this.passwordHash = hash;
        this.passwordChangedAt = now;
    }

    /** Replaces the stored hash after a parameter upgrade; the password itself is unchanged. */
    void rehash(String hash) {
        this.passwordHash = hash;
    }

    void verifyEmail(Instant now) {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = now;
        }
        if (status == AccountStatus.PENDING_VERIFICATION) {
            status = AccountStatus.ACTIVE;
        }
    }

    /** Only for an address that was just proved. */
    void changeEmail(String proven, Instant now) {
        this.email = normalizeEmail(proven);
        this.emailVerifiedAt = now;
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public boolean isMfaEnabled() {
        return mfaEnabled;
    }
}
