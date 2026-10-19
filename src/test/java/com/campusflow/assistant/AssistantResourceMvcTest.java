package com.campusflow.assistant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AssistantResourceMvcTest {
    private static final long PROJECT_ID = 7;
    private static final long USER_ID = 42;
    private static final Actor ACTOR = new Actor(USER_ID, GlobalRole.STUDENT, UUID.randomUUID());
    private final AssistantProperties properties = new AssistantProperties();
    private final AssistantContextService contexts = mock(AssistantContextService.class);
    private final AssistantGateway gateway = mock(AssistantGateway.class);
    private final SessionGuard sessions = mock(SessionGuard.class);
    private final AssistantRateLimiter limiter = new AssistantRateLimiter(Clock.systemUTC());
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        properties.setEnabled(true);
        properties.setApiKey("test-only-key");
        when(sessions.currentActor()).thenReturn(ACTOR);
        AssistantService service = new AssistantService(properties, contexts, gateway, limiter);
        mvc = MockMvcBuilders.standaloneSetup(new AssistantResource(service, sessions))
            .setControllerAdvice(new ApiProblemAdvice())
            .build();
    }

    @Test
    void invalidQuestionReturnsCanonicalProblem() throws Exception {
        mvc.perform(post(path()).contentType("application/json").content("{\"question\":\"  \",\"locale\":\"en\",\"history\":[]}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.code").value("request.invalid"));
    }

    @Test
    void inaccessibleProjectReturnsHiddenScopeProblem() throws Exception {
        doThrow(ApiException.notFound()).when(contexts).recheck(ACTOR, PROJECT_ID);
        mvc.perform(post(path()).contentType("application/json").content(validRequest()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("resource.notFound"));
    }

    @Test
    void disabledAssistantReturnsCanonicalUnavailableProblem() throws Exception {
        properties.setEnabled(false);
        mvc.perform(post(path()).contentType("application/json").content(validRequest()))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("assistant.unavailable"));
    }

    @Test
    void localRateLimitReturnsCanonical429Problem() throws Exception {
        AssistantRateLimiter.Lease active = limiter.acquire(USER_ID).orElseThrow();
        try {
            mvc.perform(post(path()).contentType("application/json").content(validRequest()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("assistant.rateLimited"));
        } finally {
            active.close();
        }
    }

    @Test
    void providerFailureAndTimeoutReturnSanitizedProblems() throws Exception {
        when(contexts.snapshot(eq(ACTOR), eq(PROJECT_ID), any())).thenReturn(
            new AssistantSnapshot(PROJECT_ID, Instant.parse("2026-10-18T00:00:00Z"), "{}", false, Map.of()));
        when(gateway.complete(any(), any()))
            .thenThrow(new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError"))
            .thenThrow(new ApiException(HttpStatus.GATEWAY_TIMEOUT, "assistant.timeout"));
        mvc.perform(post(path()).contentType("application/json").content(validRequest()))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("assistant.providerError"));
        mvc.perform(post(path()).contentType("application/json").content(validRequest()))
            .andExpect(status().isGatewayTimeout())
            .andExpect(jsonPath("$.code").value("assistant.timeout"));
    }

    private static String path() { return "/api/projects/" + PROJECT_ID + "/assistant/chat"; }
    private static String validRequest() { return "{\"question\":\"Summarize the project\",\"locale\":\"en\",\"history\":[]}"; }
}
