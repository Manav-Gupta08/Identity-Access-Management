package com.iam.audit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuditEventTest {

    @ParameterizedTest
    @ValueSource(strings = {"password", "clientSecret", "refreshToken", "recovery_code", "credentialId"})
    void refusesMetadataThatSoundsSecret(String key) {
        AuditEvent event = AuditEvent.of(AuditEventType.USER_UPDATED);

        assertThatThrownBy(() -> event.with(key, "value")).isInstanceOf(IllegalArgumentException.class);
    }
}
