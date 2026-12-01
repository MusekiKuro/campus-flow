package com.campusflow.assistant;

import java.time.Instant;
import java.util.List;

public record MentorBriefResponseDTO(
    String summary,
    String risksAndReturns,
    String teamBalance,
    List<SuggestedQuestionDTO> suggestedQuestions,
    boolean contextLimited,
    Instant asOf,
    String provider,
    String model
) {
    public record SuggestedQuestionDTO(String question, List<AssistantSourceDTO> sources) {}
}
