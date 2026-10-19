package com.campusflow.assistant;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class InceptionAssistantGateway extends AssistantHttpGateway {
    @Autowired
    InceptionAssistantGateway(AssistantProperties properties, ObjectMapper mapper) {
        this(properties, mapper, Duration.ofSeconds(30));
    }

    InceptionAssistantGateway(AssistantProperties properties, ObjectMapper mapper, Duration totalTimeout) {
        super(properties, mapper, totalTimeout, false);
    }
}
