package com.campusflow.assistant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusflow.access.Actor;
import com.campusflow.account.SessionGuard;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import com.campusflow.shared.ApiProblemAdvice;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MentorBriefResourceMvcTest {

    private static final String PATH = "/api/projects/7/assistant/mentor-brief";
    private final AssistantService service = mock(AssistantService.class);
    private final SessionGuard sessions = mock(SessionGuard.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AssistantResource(service, sessions))
        .setControllerAdvice(new ApiProblemAdvice())
        .build();

    @Test
    void returnsStructuredBrief() throws Exception {
        when(sessions.currentActor()).thenReturn(new Actor(1, GlobalRole.MENTOR, UUID.randomUUID()));
        when(service.mentorBrief(any(), eq(7L), any())).thenReturn(
            new MentorBriefResponseDTO(
                "S",
                "R",
                "B",
                List.of(
                    new MentorBriefResponseDTO.SuggestedQuestionDTO(
                        "Q?",
                        List.of(new AssistantSourceDTO("project:7", "PROJECT", "P", "/projects/7/overview"))
                    )
                ),
                false,
                Instant.parse("2026-12-01T00:00:00Z"),
                "inception",
                "mercury-2.5"
            )
        );
        mvc.perform(post(PATH).contentType("application/json").content("{\"locale\":\"kk\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary").value("S"))
            .andExpect(jsonPath("$.provider").value("inception"))
            .andExpect(jsonPath("$.suggestedQuestions[0].sources[0].id").value("project:7"));
    }

    @Test
    void forbiddenForNonMentorAndHiddenProjectUseCanonicalProblems() throws Exception {
        when(sessions.currentActor()).thenReturn(new Actor(1, GlobalRole.STUDENT, UUID.randomUUID()));
        when(service.mentorBrief(any(), eq(7L), any())).thenThrow(ApiException.forbidden());
        mvc.perform(post(PATH).contentType("application/json").content("{\"locale\":\"en\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("action.forbidden"));
        when(service.mentorBrief(any(), eq(7L), any())).thenThrow(ApiException.notFound());
        mvc.perform(post(PATH).contentType("application/json").content("{\"locale\":\"en\"}")).andExpect(status().isNotFound());
    }
}
