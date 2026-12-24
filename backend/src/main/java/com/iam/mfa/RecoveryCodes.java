package com.iam.mfa;

import com.iam.common.crypto.Hashing;
import com.iam.common.crypto.SecureTokens;
import com.iam.common.persistence.Ids;
import com.iam.common.tenancy.SystemTransactional;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Single-use codes for when the authenticator is gone. Stored as HMACs keyed with a secret kept outside the database,
 * so a stolen table alone does not allow the codes to be guessed offline.
 */
@Component
class RecoveryCodes {

    private static final int COUNT = 10;
    /** 60 bits of entropy each. */
    private static final int LENGTH = 12;

    private static final int GROUP = 4;
    private static final String PURPOSE = "recovery-code";

    private final JdbcClient jdbc;
    private final Hashing hashing;

    RecoveryCodes(JdbcClient jdbc, Hashing hashing) {
        this.jdbc = jdbc;
        this.hashing = hashing;
    }

    /** Replaces every existing code. The plaintext is returned here and nowhere else. */
    @SystemTransactional
    List<String> regenerate(UUID userId) {
        remove(userId);
        List<String> codes = Stream.generate(() -> SecureTokens.readable(LENGTH))
                .distinct()
                .limit(COUNT)
                .toList();
        codes.forEach(
                code -> jdbc.sql("INSERT INTO recovery_codes (id, user_id, code_hash) VALUES (:id, :userId, :hash)")
                        .param("id", Ids.next())
                        .param("userId", userId)
                        .param("hash", hash(userId, code))
                        .update());
        return codes.stream().map(RecoveryCodes::format).toList();
    }

    @SystemTransactional
    boolean redeem(UUID userId, String input) {
        String code = normalize(input);
        return code.length() == LENGTH
                && jdbc.sql("""
                                        UPDATE recovery_codes SET used_at = now()
                                        WHERE user_id = :userId AND code_hash = :hash AND used_at IS NULL
                                        """)
                                .param("userId", userId)
                                .param("hash", hash(userId, code))
                                .update()
                        == 1;
    }

    @SystemTransactional(readOnly = true)
    int remaining(UUID userId) {
        return jdbc.sql("SELECT count(*) FROM recovery_codes WHERE user_id = :userId AND used_at IS NULL")
                .param("userId", userId)
                .query(Integer.class)
                .single();
    }

    @SystemTransactional
    void remove(UUID userId) {
        jdbc.sql("DELETE FROM recovery_codes WHERE user_id = :userId")
                .param("userId", userId)
                .update();
    }

    private byte[] hash(UUID userId, String code) {
        return hashing.keyed(PURPOSE, userId + ":" + code);
    }

    private static String format(String code) {
        return String.join("-", code.substring(0, GROUP), code.substring(GROUP, 2 * GROUP), code.substring(2 * GROUP));
    }

    /** Forgives separators, case and the letters people commonly misread. */
    private static String normalize(String input) {
        return input.toUpperCase(Locale.ROOT)
                .replaceAll("[\\s-]", "")
                .replace('O', '0')
                .replace('I', '1')
                .replace('L', '1');
    }
}
