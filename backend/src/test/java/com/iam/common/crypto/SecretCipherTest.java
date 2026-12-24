package com.iam.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.iam.common.config.IamProperties;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private static final byte[] SECRET = "a totp seed".getBytes(StandardCharsets.UTF_8);

    private static SecretCipher cipher(int keyBytes) {
        byte[] key = new byte[keyBytes];
        new SecureRandom().nextBytes(key);
        IamProperties properties = mock(IamProperties.class);
        when(properties.crypto())
                .thenReturn(new IamProperties.Crypto(Base64.getEncoder().encodeToString(key), "unused"));
        return new SecretCipher(properties);
    }

    @Test
    void restoresWhatItEncrypted() {
        SecretCipher cipher = cipher(32);

        assertThat(cipher.decrypt(cipher.encrypt(SECRET, "user:1"), "user:1")).isEqualTo(SECRET);
    }

    @Test
    void neverProducesTheSameCiphertextTwice() {
        SecretCipher cipher = cipher(32);

        assertThat(cipher.encrypt(SECRET, "user:1")).isNotEqualTo(cipher.encrypt(SECRET, "user:1"));
    }

    @Test
    void refusesAnotherContextAnotherKeyAndTamperedData() {
        SecretCipher cipher = cipher(32);
        byte[] stored = cipher.encrypt(SECRET, "user:1");
        byte[] tampered = stored.clone();
        tampered[tampered.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(stored, "user:2")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher(32).decrypt(stored, "user:1")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(tampered, "user:1")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(new byte[5], "user:1")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void insistsOnA256BitKey() {
        assertThatThrownBy(() -> cipher(16)).hasMessageContaining("32 bytes");
    }
}
