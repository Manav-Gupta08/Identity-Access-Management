package com.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.iam.common.config.IamProperties;
import com.iam.common.crypto.SecretCipher;
import com.iam.mfa.TotpService;
import com.iam.oauth.OAuthMaintenance;
import com.iam.support.OAuthIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** What was encrypted before the key was replaced keeps working, and in the end no longer needs the old key. */
class KeyReplacementIT extends OAuthIntegrationTest {

    @Autowired
    private IamProperties properties;

    @Autowired
    private TotpService totp;

    @Autowired
    private OAuthMaintenance oauth;

    private SecretCipher before;
    private SecretCipher after;

    @BeforeEach
    void ciphers() {
        before = knowingOnly(properties.crypto().previousEncryptionKey());
        after = knowingOnly(properties.crypto().encryptionKey());
    }

    private static SecretCipher knowingOnly(String key) {
        IamProperties single = mock(IamProperties.class);
        when(single.crypto()).thenReturn(new IamProperties.Crypto(key, "", "unused"));
        return new SecretCipher(single);
    }

    @Test
    void authenticatorSeedsMoveToTheNewKey() {
        UUID userId = newTenant().owner().id();
        byte[] seed = "twenty bytes of seed".getBytes(StandardCharsets.US_ASCII);
        String context = "totp:" + userId;
        DATABASE.sql("""
                        INSERT INTO mfa_methods (id, user_id, type, label, status, secret_ciphertext)
                        VALUES (gen_random_uuid(), :userId, 'TOTP', 'Authenticator app', 'PENDING', :secret)
                        """)
                .param("userId", userId)
                .param("secret", before.encrypt(seed, context))
                .update();

        assertThat(totp.renewEncryption()).isPositive();

        byte[] stored = DATABASE.sql("SELECT secret_ciphertext FROM mfa_methods WHERE user_id = :userId")
                .param("userId", userId)
                .query(byte[].class)
                .single();
        assertThat(after.decrypt(stored, context)).isEqualTo(seed);
    }

    @Test
    void signingKeysMoveToTheNewKey() {
        Tenant tenant = newTenant();
        App app = newWebApp(tenant);
        String token = redeem(app, code(tenant.owner().browser(), app, "openid"))
                .expect(200)
                .text("access_token");
        String kid = DATABASE.sql("SELECT kid FROM signing_keys ORDER BY created_at DESC LIMIT 1")
                .query(String.class)
                .single();
        String context = "signing-key:" + kid;
        byte[] key = after.decrypt(privateKey(kid), context);
        DATABASE.sql("UPDATE signing_keys SET private_key_ciphertext = :key WHERE kid = :kid")
                .param("key", before.encrypt(key, context))
                .param("kid", kid)
                .update();

        assertThat(oauth.renewEncryption()).isPositive();

        assertThat(after.decrypt(privateKey(kid), context)).isEqualTo(key);
        assertThat(bearer(token).get("/userinfo").status()).isEqualTo(200);
    }

    private static byte[] privateKey(String kid) {
        return DATABASE.sql("SELECT private_key_ciphertext FROM signing_keys WHERE kid = :kid")
                .param("kid", kid)
                .query(byte[].class)
                .single();
    }
}
