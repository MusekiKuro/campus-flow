package com.campusflow.assistant;

import com.campusflow.shared.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;

interface AssistantGateway {
    record Result(String answer, List<String> sourceIds) {}

    record BriefQuestion(String question, List<String> sourceIds) {}

    record BriefResult(String summary, String risksAndReturns, String teamBalance, List<BriefQuestion> questions) {}

    Result complete(String context, AssistantChatRequest request);

    default BriefResult completeBrief(String context, AssistantLocale locale) {
        throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
    }
}
