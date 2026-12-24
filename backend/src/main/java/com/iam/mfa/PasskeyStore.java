package com.iam.mfa;

import com.iam.common.persistence.Ids;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.tenancy.SystemTransactional;
import java.nio.ByteBuffer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCose;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.stereotype.Repository;

/**
 * Backs Spring Security's WebAuthn support with our own tables. The WebAuthn user handle is the account ID, which
 * reveals nothing personal and never changes.
 */
@Repository
public class PasskeyStore implements UserCredentialRepository, PublicKeyCredentialUserEntityRepository {

    private final JdbcClient jdbc;

    PasskeyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    static Bytes handle(UUID userId) {
        return new Bytes(ByteBuffer.allocate(16)
                .putLong(userId.getMostSignificantBits())
                .putLong(userId.getLeastSignificantBits())
                .array());
    }

    static UUID userId(Bytes handle) {
        ByteBuffer buffer = ByteBuffer.wrap(handle.getBytes());
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    @Override
    @SystemTransactional
    public void save(CredentialRecord credential) {
        int updated = jdbc.sql("""
                        UPDATE webauthn_credentials SET signature_count = :count, backup_state = :backupState, last_used_at = :lastUsed
                        WHERE credential_id = :credentialId
                        """)
                .param("count", credential.getSignatureCount())
                .param("backupState", credential.isBackupState())
                .param("lastUsed", Times.utc(credential.getLastUsed()))
                .param("credentialId", credential.getCredentialId().getBytes())
                .update();
        if (updated > 0) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO webauthn_credentials (id, user_id, credential_id, public_key, signature_count,
                            uv_initialized, transports, backup_eligible, backup_state, attestation_object,
                            client_data_json, label)
                        VALUES (:id, :userId, :credentialId, :publicKey, :count, :uv, :transports, :backupEligible,
                            :backupState, :attestation, :clientData, :label)
                        """)
                .param("id", Ids.next())
                .param("userId", userId(credential.getUserEntityUserId()))
                .param("credentialId", credential.getCredentialId().getBytes())
                .param("publicKey", credential.getPublicKey().getBytes())
                .param("count", credential.getSignatureCount())
                .param("uv", credential.isUvInitialized())
                .param(
                        "transports",
                        PgArrays.of(credential.getTransports().stream()
                                .map(AuthenticatorTransport::getValue)
                                .toList()))
                .param("backupEligible", credential.isBackupEligible())
                .param("backupState", credential.isBackupState())
                .param("attestation", bytes(credential.getAttestationObject()))
                .param("clientData", bytes(credential.getAttestationClientDataJSON()))
                .param("label", credential.getLabel())
                .update();
    }

    @Override
    @SystemTransactional(readOnly = true)
    public CredentialRecord findByCredentialId(Bytes credentialId) {
        return jdbc.sql("SELECT * FROM webauthn_credentials WHERE credential_id = :id")
                .param("id", credentialId.getBytes())
                .query((rs, n) -> map(rs))
                .optional()
                .orElse(null);
    }

    @Override
    @SystemTransactional(readOnly = true)
    public List<CredentialRecord> findByUserId(Bytes handle) {
        return jdbc.sql("SELECT * FROM webauthn_credentials WHERE user_id = :userId ORDER BY created_at")
                .param("userId", userId(handle))
                .query((rs, n) -> map(rs))
                .list();
    }

    public record Passkey(UUID id, String label, boolean synced, Instant createdAt, Instant lastUsedAt) {}

    @SystemTransactional(readOnly = true)
    List<Passkey> list(UUID userId) {
        return jdbc.sql("""
                        SELECT id, label, backup_eligible AS synced, created_at, last_used_at
                        FROM webauthn_credentials WHERE user_id = :userId ORDER BY created_at
                        """).param("userId", userId).query(Passkey.class).list();
    }

    /** @return the label, or null when the user owns no such passkey */
    @SystemTransactional
    String remove(UUID userId, UUID id) {
        return jdbc.sql("DELETE FROM webauthn_credentials WHERE id = :id AND user_id = :userId RETURNING label")
                .param("id", id)
                .param("userId", userId)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    @SystemTransactional
    void removeAll(UUID userId) {
        jdbc.sql("DELETE FROM webauthn_credentials WHERE user_id = :userId")
                .param("userId", userId)
                .update();
    }

    @Override
    @SystemTransactional(readOnly = true)
    public PublicKeyCredentialUserEntity findById(Bytes handle) {
        return entity(userId(handle));
    }

    /** Spring looks users up by principal name, which for us is the account ID. */
    @Override
    @SystemTransactional(readOnly = true)
    public PublicKeyCredentialUserEntity findByUsername(String username) {
        return entity(UUID.fromString(username));
    }

    private PublicKeyCredentialUserEntity entity(UUID userId) {
        return jdbc.sql("SELECT email, display_name FROM users WHERE id = :id")
                .param("id", userId)
                .query((rs, n) -> (PublicKeyCredentialUserEntity) ImmutablePublicKeyCredentialUserEntity.builder()
                        .id(handle(userId))
                        .name(rs.getString("email"))
                        .displayName(rs.getString("display_name"))
                        .build())
                .optional()
                .orElse(null);
    }

    @Override
    public void save(PublicKeyCredentialUserEntity userEntity) {
        throw new UnsupportedOperationException("Accounts are managed by the identity module");
    }

    @Override
    public void delete(Bytes id) {
        throw new UnsupportedOperationException("Use remove(userId, id), which checks ownership");
    }

    private static CredentialRecord map(ResultSet rs) throws SQLException {
        Instant created = Times.instant(rs, "created_at");
        Instant lastUsed = Times.instant(rs, "last_used_at");
        return ImmutableCredentialRecord.builder()
                .credentialType(PublicKeyCredentialType.PUBLIC_KEY)
                .credentialId(new Bytes(rs.getBytes("credential_id")))
                .userEntityUserId(handle(rs.getObject("user_id", UUID.class)))
                .publicKey(new ImmutablePublicKeyCose(rs.getBytes("public_key")))
                .signatureCount(rs.getLong("signature_count"))
                .uvInitialized(rs.getBoolean("uv_initialized"))
                .transports(PgArrays.strings(rs, "transports").stream()
                        .map(AuthenticatorTransport::valueOf)
                        .collect(Collectors.toUnmodifiableSet()))
                .backupEligible(rs.getBoolean("backup_eligible"))
                .backupState(rs.getBoolean("backup_state"))
                .attestationObject(new Bytes(rs.getBytes("attestation_object")))
                .attestationClientDataJSON(new Bytes(rs.getBytes("client_data_json")))
                .label(rs.getString("label"))
                .created(created)
                .lastUsed(lastUsed == null ? created : lastUsed)
                .build();
    }

    private static byte[] bytes(Bytes value) {
        return value == null ? null : value.getBytes();
    }
}
