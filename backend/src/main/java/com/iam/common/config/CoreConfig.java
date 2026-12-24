package com.iam.common.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class CoreConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
