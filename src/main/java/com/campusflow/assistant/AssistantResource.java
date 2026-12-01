package com.campusflow.assistant;

import com.campusflow.account.SessionGuard;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AssistantResource {

    private final AssistantService assistant;
    private final SessionGuard sessions;

    AssistantResource(AssistantService assistant, SessionGuard sessions) {
        this.assistant = assistant;
        this.sessions = sessions;
    }

    @GetMapping("/api/projects/{projectId}/assistant/status")
    AssistantStatusDTO status(@PathVariable @Min(1) long projectId) {
        return assistant.status(sessions.currentActor(), projectId);
    }

    @PostMapping("/api/projects/{projectId}/assistant/mentor-brief")
    MentorBriefResponseDTO mentorBrief(@PathVariable @Min(1) long projectId, @RequestBody MentorBriefRequest request) {
        return assistant.mentorBrief(sessions.currentActor(), projectId, request);
    }

    @PostMapping("/api/projects/{projectId}/assistant/chat")
    AssistantChatResponse chat(@PathVariable @Min(1) long projectId, @RequestBody AssistantChatRequest request) {
        return assistant.chat(sessions.currentActor(), projectId, request);
    }
}
