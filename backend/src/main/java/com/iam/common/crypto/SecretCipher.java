package com.iam.common.crypto;

import com.iam.common.config.IamProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM encryption for secrets that must be recoverable, such as TOTP seeds and signing keys.
 *
 * <p>Layout: format byte, 12-byte nonce, ciphertext with tag. The context (for example the owning user's ID) is
 * authenticated but not stored, so a ciphertext copied onto another row fails to decrypt.
 *
 * <p>To replace the key, the platform is given both: it writes with the current one, reads with either, and
 * housekeeping encrypts anew what still depends on the previous one.
 */
@Component
public class SecretCipher {

    private static final byte FORMAT = 1;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BYTES = 32;

    private final SecretKeySpec key;
    private final SecretKeySpec previousKey;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(IamProperties properties) {
        IamProperties.Crypto keys = properties.crypto();
        this.key = key(keys.encryptionKey());
        this.previousKey = keys.previousEncryptionKey().isEmpty() ? null : key(keys.previousEncryptionKey());
    }

    private static SecretKeySpec key(String encoded) {
        byte[] raw = Base64.getDecoder().decode(encoded);
        if (raw.length != KEY_BYTES) {
            throw new IllegalStateException("Encryption keys must decode to exactly 32 bytes");
        }
        return new SecretKeySpec(raw, "AES");
    }

    public byte[] encrypt(byte[] plaintext, String context) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            random.nextBytes(nonce);
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, key, nonce, context).doFinal(plaintext);
            return ByteBuffer.allocate(1 + NONCE_BYTES + sealed.length)
                    .put(FORMAT)
                    .put(nonce)
                    .put(sealed)
                    .array();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Encryption failed", ex);
        }
    }

    public byte[] decrypt(byte[] stored, String context) {
        return open(stored, context).plaintext();
    }

    /** Whether a key is being replaced, so stored values may need to be encrypted anew. */
    public boolean isReplacingKey() {
        return previousKey != null;
    }

    /** @return the value under the current key, or empty if it already is */
    public Optional<byte[]> renew(byte[] stored, String context) {
        Opened opened = open(stored, context);
        return opened.outdated() ? Optional.of(encrypt(opened.plaintext(), context)) : Optional.empty();
    }

    /** @param outdated whether only the previous key fitted */
    private record Opened(byte[] plaintext, boolean outdated) {}

    private Opened open(byte[] stored, String context) {
        ByteBuffer buffer = ByteBuffer.wrap(stored);
        if (stored.length <= 1 + NONCE_BYTES || buffer.get() != FORMAT) {
            throw new IllegalStateException("Unrecognised ciphertext format");
        }
        byte[] nonce = new byte[NONCE_BYTES];
        buffer.get(nonce);
        byte[] sealed = new byte[buffer.remaining()];
        buffer.get(sealed);
        try {
            try {
                return new Opened(
                        cipher(Cipher.DECRYPT_MODE, key, nonce, context).doFinal(sealed), false);
            } catch (AEADBadTagException ex) {
                if (previousKey == null) {
                    throw ex;
                }
                return new Opened(
                        cipher(Cipher.DECRYPT_MODE, previousKey, nonce, context).doFinal(sealed), true);
            }
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Decryption failed", ex);
        }
    }

    private static Cipher cipher(int mode, SecretKeySpec key, byte[] nonce, String context)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
