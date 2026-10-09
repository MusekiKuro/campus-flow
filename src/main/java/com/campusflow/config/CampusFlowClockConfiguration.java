package com.campusflow.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CampusFlowClockConfiguration {

    @Bean
    Clock campusFlowClock() {
        return Clock.systemUTC();
    }
}
