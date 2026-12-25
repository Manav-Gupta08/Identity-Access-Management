package com.iam.oauth;

import com.iam.common.config.IamProperties;
import com.iam.common.crypto.SecretCipher;
import com.iam.common.persistence.Times;
import com.iam.common.tenancy.SystemTransactional;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The RSA keys that sign tokens. Private halves are encrypted at rest under a separate key. Rotation publishes a new
 * key first and signs with it only after a delay, so clients caching the key set are never surprised; the old key
 * stays published until every token it signed has expired.
 */
@Component
class SigningKeys implements JWKSource<SecurityContext> {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);
    private static final Duration CACHE = Duration.ofMinutes(1);
    private static final Duration ANNOUNCEMENT = Duration.ofMinutes(10);

    private record Key(JWK jwk, Instant createdAt) {}

    private record Snapshot(List<Key> keys, Instant loadedAt) {}

    private final Vault vault;
    private final Clock clock;
    private volatile Snapshot snapshot = new Snapshot(List.of(), Instant.EPOCH);

    SigningKeys(@Lazy Vault vault, Clock clock) {
        this.vault = vault;
        this.clock = clock;
    }

    @Override
    public List<JWK> get(JWKSelector selector, SecurityContext context) {
        return selector.select(new JWKSet(current().stream().map(Key::jwk).toList()));
    }

    /** Picks the newest key that has been announced long enough, or the only one there is. */
    JWK signingKey() {
        List<Key> keys = current();
        Instant announcedBefore = clock.instant().minus(ANNOUNCEMENT);
        return keys.stream()
                .filter(key -> key.createdAt().isBefore(announcedBefore))
                .findFirst()
                .orElse(keys.getLast())
                .jwk();
    }

    /** @return whether a new key was created */
    boolean rotateIfDue() {
        boolean rotated = vault.rotateIfDue();
        if (rotated) {
            snapshot = new Snapshot(List.of(), Instant.EPOCH);
        }
        return rotated;
    }

    int renewEncryption() {
        return vault.renewEncryption();
    }

    /** Newest first. */
    private List<Key> current() {
        Snapshot cached = snapshot;
        Instant now = clock.instant();
        if (cached.keys().isEmpty() || cached.loadedAt().plus(CACHE).isBefore(now)) {
            cached = new Snapshot(vault.load(), now);
            snapshot = cached;
        }
        return cached.keys();
    }

    /** Database access, separate so that transactions apply. */
    @Component
    static class Vault {

        private static final int KEY_BITS = 2048;
        /** Arbitrary but fixed: serialises key creation across instances. */
        private static final long LOCK = 7_301_944_210L;

        private final JdbcClient jdbc;
        private final SecretCipher cipher;
        private final IamProperties.SigningKeys settings;
        private final Clock clock;

        Vault(JdbcClient jdbc, SecretCipher cipher, IamProperties properties, Clock clock) {
            this.jdbc = jdbc;
            this.cipher = cipher;
            this.settings = properties.signingKeys();
            this.clock = clock;
        }

        @SystemTransactional
        public List<Key> load() {
            List<Key> keys = read();
            if (keys.isEmpty()) {
                lock();
                keys = read();
                if (keys.isEmpty()) {
                    generate();
                    keys = read();
                }
            }
            return keys;
        }

        @SystemTransactional
        public boolean rotateIfDue() {
            lock();
            jdbc.sql("DELETE FROM signing_keys WHERE retires_at < now()").update();
            List<Key> keys = read();
            if (!keys.isEmpty()
                    && keys.getFirst()
                            .createdAt()
                            .plus(settings.rotationInterval())
                            .isAfter(clock.instant())) {
                return false;
            }
            jdbc.sql("UPDATE signing_keys SET retires_at = :at WHERE retires_at IS NULL")
                    .param("at", Times.utc(clock.instant().plus(settings.overlap())))
                    .update();
            generate();
            return true;
        }

        @SystemTransactional
        public int renewEncryption() {
            if (!cipher.isReplacingKey()) {
                return 0;
            }
            record Stored(String kid, byte[] privateKey) {}
            lock();
            return jdbc
                    .sql("SELECT kid, private_key_ciphertext FROM signing_keys")
                    .query((rs, n) -> new Stored(rs.getString("kid"), rs.getBytes("private_key_ciphertext")))
                    .list()
                    .stream()
                    .mapToInt(stored -> cipher.renew(stored.privateKey(), context(stored.kid()))
                            .map(renewed -> jdbc.sql(
                                            "UPDATE signing_keys SET private_key_ciphertext = :key WHERE kid = :kid")
                                    .param("key", renewed)
                                    .param("kid", stored.kid())
                                    .update())
                            .orElse(0))
                    .sum();
        }

        private void lock() {
            jdbc.sql("SELECT pg_advisory_xact_lock(:key)")
                    .param("key", LOCK)
                    .query((rs, n) -> true)
                    .single();
        }

        private void generate() {
            try {
                RSAKey key = new RSAKeyGenerator(KEY_BITS)
                        .keyUse(KeyUse.SIGNATURE)
                        .algorithm(JWSAlgorithm.RS256)
                        .keyIDFromThumbprint(true)
                        .generate();
                jdbc.sql("""
                                INSERT INTO signing_keys (kid, algorithm, public_jwk, private_key_ciphertext)
                                VALUES (:kid, 'RS256', cast(:public AS jsonb), :private)
                                """)
                        .param("kid", key.getKeyID())
                        .param("public", key.toPublicJWK().toJSONString())
                        .param(
                                "private",
                                cipher.encrypt(
                                        key.toJSONString().getBytes(StandardCharsets.UTF_8), context(key.getKeyID())))
                        .update();
                log.info("Created signing key {}", key.getKeyID());
            } catch (JOSEException ex) {
                throw new IllegalStateException("Could not generate a signing key", ex);
            }
        }

        private List<Key> read() {
            return jdbc.sql("SELECT kid, private_key_ciphertext, created_at FROM signing_keys ORDER BY created_at DESC")
                    .query((rs, n) -> new Key(
                            parse(cipher.decrypt(rs.getBytes("private_key_ciphertext"), context(rs.getString("kid")))),
                            Times.instant(rs, "created_at")))
                    .list();
        }

        private static JWK parse(byte[] value) {
            try {
                return JWK.parse(new String(value, StandardCharsets.UTF_8));
            } catch (ParseException ex) {
                throw new IllegalStateException("A stored signing key is unreadable", ex);
            }
        }

        private static String context(String kid) {
            return "signing-key:" + kid;
        }
    }
}
