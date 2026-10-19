package com.campusflow.assistant;

import java.time.Instant;
import java.util.Map;

record AssistantSnapshot(long projectId, Instant asOf, String context, boolean contextLimited,
                         Map<String, AssistantSourceDTO> sources) {}
