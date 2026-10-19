package com.campusflow.assistant;

import java.util.List;
import org.springframework.http.HttpStatus;
import com.campusflow.shared.ApiException;

final class AssistantRequestValidator {
    private static final int MAX_HISTORY_MESSAGES = 6;
    private static final int MAX_HISTORY_TOTAL = 12000;

    void validate(AssistantChatRequest request) {
        if (request == null || request.question() == null || request.locale() == null) throw invalid();
        String question = request.question().strip();
        if (question.isEmpty() || question.length() > 2000) throw invalid();
        List<AssistantMessageDTO> history = request.history();
        if (history == null) return;
        if (history.size() > MAX_HISTORY_MESSAGES) throw invalid();
        int total = 0;
        for (AssistantMessageDTO message : history) {
            if (message == null || !("user".equals(message.role()) || "assistant".equals(message.role())) ||
                message.content() == null || message.content().isBlank() || message.content().length() > 6000) throw invalid();
            total += message.content().length();
        }
        if (total > MAX_HISTORY_TOTAL) throw invalid();
    }

    static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "request.invalid"); }

    static String boundedQuestion(AssistantChatRequest request) { return request.question().strip(); }
}
