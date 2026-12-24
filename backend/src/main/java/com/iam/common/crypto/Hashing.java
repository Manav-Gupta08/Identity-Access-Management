package com.iam.common.crypto;

import com.iam.common.config.IamProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * One-way digests for values that only ever need to be compared.
 *
 * <p>Plain SHA-256 is for random tokens with at least 128 bits of entropy, where a slow hash adds cost but no
 * security. Anything guessable, such as a recovery code, goes through the keyed variant.
 */
@Component
public class Hashing {

    private static final String HMAC = "HmacSHA256";
    private static final int MIN_KEY_BYTES = 32;

    private final SecretKeySpec key;

    public Hashing(IamProperties properties) {
        byte[] raw = Base64.getDecoder().decode(properties.crypto().hmacKey());
        if (raw.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("iam.crypto.hmac-key must decode to at least 32 bytes");
        }
        this.key = new SecretKeySpec(raw, HMAC);
    }

    public static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** @param purpose separates uses of the key, so equal inputs for different purposes never collide */
    public byte[] keyed(String purpose, String value) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(key);
            mac.update(purpose.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
