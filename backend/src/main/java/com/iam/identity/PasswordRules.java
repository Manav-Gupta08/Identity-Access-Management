package com.iam.identity;

import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.persistence.PgArrays;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Judges new passwords by length, known-bad lists and history rather than by character classes. Someone in several
 * organizations gets the strictest combination of their policies, since one password serves all of them.
 */
@Component
class PasswordRules {

    /** Upper bound that keeps hashing cost predictable while still allowing long passphrases. */
    private static final int MAX_LENGTH = 128;

    private static final int DEFAULT_MIN_LENGTH = 12;
    private static final int DEFAULT_HISTORY = 5;
    private static final int MIN_CONTEXT_WORD = 4;

    private final JdbcClient jdbc;
    private final PasswordHasher hasher;
    private final Set<String> commonPasswords;

    PasswordRules(JdbcClient jdbc, PasswordHasher hasher) throws IOException {
        this.jdbc = jdbc;
        this.hasher = hasher;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("security/common-passwords.txt").getInputStream(), StandardCharsets.UTF_8))) {
            this.commonPasswords = reader.lines().collect(Collectors.toUnmodifiableSet());
        }
    }

    record Effective(int minLength, int history, List<String> blocklist) {}

    Effective effectiveFor(UUID userId) {
        return jdbc.sql("""
                        SELECT coalesce(max(p.password_min_length), :minLength) AS min_length,
                               coalesce(max(p.password_history_count), :history) AS history,
                               coalesce(array_agg(DISTINCT lower(b.word)) FILTER (WHERE b.word IS NOT NULL), '{}') AS blocklist
                        FROM organization_memberships m
                        JOIN security_policies p ON p.organization_id = m.organization_id
                        LEFT JOIN LATERAL unnest(p.password_blocklist) AS b(word) ON true
                        WHERE m.user_id = :userId AND m.status = 'ACTIVE'
                        """)
                .param("minLength", DEFAULT_MIN_LENGTH)
                .param("history", DEFAULT_HISTORY)
                .param("userId", userId)
                .query((rs, row) ->
                        new Effective(rs.getInt("min_length"), rs.getInt("history"), PgArrays.strings(rs, "blocklist")))
                .single();
    }

    static Effective defaults() {
        return new Effective(DEFAULT_MIN_LENGTH, DEFAULT_HISTORY, List.of());
    }

    /** Checks everything that needs no database access and reports all problems together. */
    void check(String password, Effective rules, String email, String displayName) {
        List<String> problems = new ArrayList<>();
        int length = password.codePointCount(0, password.length());
        String lower = password.toLowerCase(Locale.ROOT);
        if (length < rules.minLength()) {
            problems.add("Use at least " + rules.minLength() + " characters");
        }
        if (length > MAX_LENGTH) {
            problems.add("Use at most " + MAX_LENGTH + " characters");
        }
        if (commonPasswords.contains(lower)) {
            problems.add("This password appears in lists of commonly used passwords");
        }
        if (rules.blocklist().stream().anyMatch(lower::contains)) {
            problems.add("This password contains a word your organization does not allow");
        }
        if (containsPersonalWord(lower, email, displayName)) {
            problems.add("Leave out your name and email address");
        }
        if (lower.chars().distinct().count() < 4) {
            problems.add("Use a wider mix of characters");
        }
        if (!problems.isEmpty()) {
            throw rejected(problems);
        }
    }

    /** Compares against recent hashes. Each comparison is a full hash, so callers do this last. */
    void checkHistory(UUID userId, String password, Effective rules) {
        if (rules.history() == 0) {
            return;
        }
        List<String> recent = jdbc.sql(
                        "SELECT password_hash FROM password_history WHERE user_id = :userId ORDER BY created_at DESC LIMIT :limit")
                .param("userId", userId)
                .param("limit", rules.history())
                .query(String.class)
                .list();
        if (recent.stream().anyMatch(hash -> hasher.matches(password, hash))) {
            throw rejected(List.of("Choose a password you have not used recently"));
        }
    }

    private static boolean containsPersonalWord(String password, String email, String displayName) {
        String localPart = email.substring(0, email.indexOf('@'));
        return java.util.stream.Stream.concat(
                        java.util.stream.Stream.of(localPart),
                        java.util.Arrays.stream(
                                displayName.toLowerCase(Locale.ROOT).split("\\s+")))
                .filter(word -> word.length() >= MIN_CONTEXT_WORD)
                .anyMatch(password::contains);
    }

    private static ApiException rejected(List<String> problems) {
        return new ApiException(ErrorCode.PASSWORD_REJECTED, String.join(". ", problems) + ".")
                .with("problems", problems);
    }
}
