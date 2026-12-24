package com.iam.application;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Credentials and protocol settings with which an application talks to the authorization server. */
@Entity
@Table(name = "oauth_clients")
@DynamicUpdate
public class OAuthClient extends VersionedEntity {

    public enum Type {
        CONFIDENTIAL,
        PUBLIC
    }

    public enum Status {
        ACTIVE,
        /** Permanent: a revoked client is never reactivated. */
        REVOKED
    }

    @Column(nullable = false, updatable = false)
    private UUID organizationId;

    @Column(nullable = false, updatable = false)
    private UUID applicationId;

    @Column(nullable = false, updatable = false)
    private String clientId;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Type type;

    @Column(nullable = false)
    private String authMethod;

    private String secretHash;
    private String secretHint;
    private Instant secretRotatedAt;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> grantTypes;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> scopes;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> redirectUris = List.of();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> postLogoutRedirectUris = List.of();

    private boolean requireConsent;
    private int accessTokenTtlSeconds;
    private int refreshTokenTtlSeconds;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    protected OAuthClient() {}

    OAuthClient(Application application, UUID organizationId, String clientId) {
        super(Ids.next());
        this.organizationId = organizationId;
        this.applicationId = application.getId();
        this.clientId = clientId;
        boolean confidential =
                application.getType() == Application.Type.WEB || application.getType() == Application.Type.MACHINE;
        this.type = confidential ? Type.CONFIDENTIAL : Type.PUBLIC;
        this.grantTypes = switch (application.getType()) {
            case MACHINE -> List.of("client_credentials");
            case WEB -> List.of("authorization_code", "refresh_token");
            // Browser and device apps get no refresh token, because they cannot store one safely.
            case SPA, NATIVE -> List.of("authorization_code");
        };
    }

    void apply(ClientSettings settings) {
        this.name = settings.name().trim();
        this.authMethod = type == Type.PUBLIC ? "none" : settings.authMethod();
        this.scopes = settings.scopes().stream().distinct().sorted().toList();
        this.redirectUris = settings.redirectUris().stream().distinct().toList();
        this.postLogoutRedirectUris =
                settings.postLogoutRedirectUris().stream().distinct().toList();
        this.requireConsent = settings.requireConsent();
        this.accessTokenTtlSeconds = settings.accessTokenTtlSeconds();
        this.refreshTokenTtlSeconds = settings.refreshTokenTtlSeconds();
    }

    void changeSecret(String hash, String hint, Instant now) {
        this.secretHash = hash;
        this.secretHint = hint;
        this.secretRotatedAt = now;
    }

    void revoke() {
        this.status = Status.REVOKED;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public String getClientId() {
        return clientId;
    }

    public Type getType() {
        return type;
    }

    public boolean isRevoked() {
        return status == Status.REVOKED;
    }

    public List<String> getScopes() {
        return scopes;
    }
}
