package com.campusflow.assistant;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AssistantProperties.class)
class AssistantConfiguration {
    @Bean AssistantRateLimiter assistantRateLimiter(Clock clock) { return new AssistantRateLimiter(clock); }
}
