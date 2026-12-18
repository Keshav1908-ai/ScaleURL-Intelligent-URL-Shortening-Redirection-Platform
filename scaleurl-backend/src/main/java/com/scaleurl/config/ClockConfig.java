package com.scaleurl.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Injected everywhere "now" matters, so expiry logic is testable. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
