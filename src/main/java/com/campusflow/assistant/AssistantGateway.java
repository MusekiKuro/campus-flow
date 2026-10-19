package com.campusflow.assistant;

import java.util.List;

interface AssistantGateway {
    record Result(String answer, List<String> sourceIds) {}
    Result complete(String context, AssistantChatRequest request);
}
