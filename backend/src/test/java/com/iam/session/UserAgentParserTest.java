package com.iam.session;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UserAgentParserTest {

    @ParameterizedTest
    @CsvSource({
        "Mozilla/5.0 (Windows NT 10.0) AppleWebKit/537.36 Chrome/140.0 Safari/537.36 Edg/140.0, Edge, Windows",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605 Version/18 Safari/605, Safari, macOS",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) CriOS/140 Mobile Safari/604, Chrome, iOS",
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36, Chrome, Android",
        "Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0, Firefox, Linux"
    })
    void recognisesCommonBrowsers(String userAgent, String browser, String system) {
        assertThat(UserAgentParser.browser(userAgent)).isEqualTo(browser);
        assertThat(UserAgentParser.operatingSystem(userAgent)).isEqualTo(system);
    }

    @Test
    void admitsWhenItDoesNotKnow() {
        assertThat(UserAgentParser.browser("something else")).isNull();
        assertThat(UserAgentParser.browser(null)).isNull();
    }
}
