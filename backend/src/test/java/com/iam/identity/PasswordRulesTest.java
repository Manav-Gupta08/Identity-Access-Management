package com.iam.identity;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.iam.common.error.ApiException;
import com.iam.identity.PasswordRules.Effective;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;

class PasswordRulesTest {

    private static final Effective STRICT = new Effective(12, 0, List.of("acme"));

    private final PasswordRules rules;

    PasswordRulesTest() throws IOException {
        rules = new PasswordRules(mock(JdbcClient.class), mock(PasswordHasher.class));
    }

    private void check(String password) {
        rules.check(password, STRICT, "lovelace@example.test", "Ada Byron King");
    }

    @ParameterizedTest
    @ValueSource(strings = {"correct horse battery staple", "tr0ubador&three-more", "пароль длинный и свой"})
    void acceptsLongPasswordsWithoutDemandingCharacterClasses(String password) {
        assertThatCode(() -> check(password)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({
        "short-one, at least 12",
        "ACME-winter-coat, word your organization",
        "my-lovelace-secret, name and email",
        "the-Byron-passage, name and email",
        "abababababababab, wider mix"
    })
    void explainsWhatIsWrong(String password, String explanation) {
        assertThatThrownBy(() -> check(password))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining(explanation);
    }

    @Test
    void refusesCommonPasswordsWhateverTheirCase() {
        assertThatThrownBy(() ->
                        rules.check("Password123", new Effective(8, 0, List.of()), "lovelace@example.test", "Ada"))
                .hasMessageContaining("commonly used");
    }

    @Test
    void capsLengthToBoundHashingCost() {
        assertThatThrownBy(() -> check("long and varied ".repeat(9))).hasMessageContaining("at most 128");
    }
}
