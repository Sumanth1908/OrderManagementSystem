package com.example.oms.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Provides the single {@link Clock} bean every time-dependent class is constructed with,
 * instead of calling {@code Instant.now()} directly — this is what lets tests substitute a
 * fixed or offset clock rather than depending on wall-clock time.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
