package com.iam.application;

import com.iam.common.crypto.Hashing;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Hashes client secrets with plain SHA-256. That would be wrong for passwords, but these secrets are always generated
 * here with 256 random bits: they cannot be guessed offline, so a slow hash would only tax every token request.
 */
public final class ClientSecrets implements PasswordEncoder {

    private static final String PREFIX = "{sha256}";

    @Override
    public String encode(CharSequence secret) {
        return secret == null ? null : hash(secret);
    }

    private static String hash(CharSequence secret) {
        return PREFIX + HexFormat.of().formatHex(Hashing.sha256(secret.toString()));
    }

    @Override
    public boolean matches(CharSequence secret, String stored) {
        return secret != null
                && stored != null
                && stored.startsWith(PREFIX)
                && MessageDigest.isEqual(
                        hash(secret).getBytes(StandardCharsets.US_ASCII), stored.getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public boolean upgradeEncoding(String stored) {
        return false;
    }
}
