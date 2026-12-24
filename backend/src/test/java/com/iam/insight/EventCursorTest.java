package com.iam.insight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iam.common.error.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EventCursorTest {

    @Test
    void survivesARoundTripWithMicroseconds() {
        EventCursor cursor = new EventCursor(Instant.ofEpochSecond(1_000, 123_456_000), UUID.randomUUID());

        assertThat(EventCursor.decode(cursor.encode())).isEqualTo(cursor);
        assertThat(EventCursor.decode(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "%%%", "bm90LWEtY3Vyc29y"})
    void rejectsAnythingElse(String cursor) {
        assertThatThrownBy(() -> EventCursor.decode(cursor)).isInstanceOf(ApiException.class);
    }
}
