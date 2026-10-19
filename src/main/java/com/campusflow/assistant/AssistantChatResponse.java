package com.campusflow.assistant;

import java.time.Instant;
import java.util.List;

public record AssistantChatResponse(String answer, List<AssistantSourceDTO> sources, boolean contextLimited,
                                    Instant asOf, String model) {}
