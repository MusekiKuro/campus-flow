package com.campusflow.assistant;

import java.util.List;

public record AssistantChatRequest(String question, AssistantLocale locale, List<AssistantMessageDTO> history) {}
