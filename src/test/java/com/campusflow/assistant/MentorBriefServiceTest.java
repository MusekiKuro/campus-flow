package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpStatus;

class MentorBriefServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final MentorBriefRequest REQUEST = new MentorBriefRequest(AssistantLocale.ru);

    private static final class FakeGateway implements AssistantGateway {

        private final AtomicInteger calls = new AtomicInteger();
        private final java.util.function.Supplier<BriefResult> behaviour;

        FakeGateway(java.util.function.Supplier<BriefResult> behaviour) {
            this.behaviour = behaviour;
        }

        @Override
        public Result complete(String context, AssistantChatRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public BriefResult completeBrief(String context, AssistantLocale locale) {
            calls.incrementAndGet();
            return behaviour.get();
        }
    }

    /** Counts every access recheck and fails with 404 on the check number revokeAt (mentor reassigned). */
    private static final class FakeContexts extends MentorBriefContextService {

        int checks;
        final int revokeAt;

        FakeContexts(int revokeAt) {
            super(null, null, null, null, null, null);
            this.revokeAt = revokeAt;
        }

        @Override
        void recheck(Actor actor, long projectId) {
            checks++;
            if (actor.role() != GlobalRole.MENTOR && actor.role() != GlobalRole.ADMIN) throw ApiException.forbidden();
            if (checks == revokeAt) throw ApiException.notFound();
        }

        @Override
        AssistantSnapshot snapshot(Actor actor, long projectId) {
            recheck(actor, projectId);
            return new AssistantSnapshot(
                projectId,
                NOW,
                "{}",
                false,
                Map.of(
                    "project:12",
                    new AssistantSourceDTO("project:12", "PROJECT", "P", "/projects/12/overview"),
                    "task:5",
                    new AssistantSourceDTO("task:5", "TASK", "T", "/projects/12/tasks?task=5")
                )
            );
        }
    }

    private static AssistantGateway.BriefResult valid(String... ids) {
        List<AssistantGateway.BriefQuestion> questions = List.of(
            new AssistantGateway.BriefQuestion("Q1?", List.of(ids)),
            new AssistantGateway.BriefQuestion("Q2?", List.of(ids)),
            new AssistantGateway.BriefQuestion("Q3?", List.of(ids))
        );
        return new AssistantGateway.BriefResult("Summary", "Risks", "Balance", questions);
    }

    private static AssistantProperties properties(boolean inception, boolean openRouter) {
        AssistantProperties properties = new AssistantProperties();
        properties.setEnabled(true);
        if (inception) properties.setApiKey("inception-test");
        if (openRouter) new Binder(
            new MapConfigurationPropertySource(Map.of("campusflow.assistant.openrouter-api-key", "openrouter-test"))
        ).bind("campusflow.assistant", Bindable.ofInstance(properties));
        return properties;
    }

    private static AssistantRateLimiter limiter() {
        return new AssistantRateLimiter(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Actor actor(GlobalRole role) {
        return new Actor(7L, role, UUID.randomUUID());
    }

    private static AssistantService service(
        AssistantProperties properties,
        FakeContexts contexts,
        AssistantGateway primary,
        AssistantGateway backup,
        AssistantRateLimiter limiter
    ) {
        return new AssistantService(properties, null, primary, backup, limiter, contexts);
    }

    @Test
    void primarySuccessReportsInceptionProviderAndSources() {
        FakeGateway primary = new FakeGateway(() -> valid("project:12", "task:5"));
        FakeGateway backup = new FakeGateway(() -> valid("project:12"));
        MentorBriefResponseDTO response = service(
            properties(true, true),
            new FakeContexts(Integer.MAX_VALUE),
            primary,
            backup,
            limiter()
        ).mentorBrief(actor(GlobalRole.MENTOR), 12, REQUEST);
        assertEquals("inception", response.provider());
        assertEquals("mercury-2.5", response.model());
        assertEquals(3, response.suggestedQuestions().size());
        assertEquals("task:5", response.suggestedQuestions().get(0).sources().get(1).id());
        assertEquals(0, backup.calls.get());
    }

    @Test
    void fallsBackToOpenRouterAfterInception429And502() {
        for (HttpStatus status : List.of(HttpStatus.TOO_MANY_REQUESTS, HttpStatus.BAD_GATEWAY)) {
            String code = status == HttpStatus.TOO_MANY_REQUESTS ? "assistant.rateLimited" : "assistant.providerError";
            FakeGateway primary = new FakeGateway(() -> {
                throw new ApiException(status, code);
            });
            FakeGateway backup = new FakeGateway(() -> valid("project:12"));
            AssistantRateLimiter limiter = limiter();
            MentorBriefResponseDTO response = service(
                properties(true, true),
                new FakeContexts(Integer.MAX_VALUE),
                primary,
                backup,
                limiter
            ).mentorBrief(actor(GlobalRole.ADMIN), 12, REQUEST);
            assertEquals("openrouter", response.provider());
            assertEquals("openrouter/free", response.model());
            assertEquals(1, primary.calls.get());
            assertEquals(1, backup.calls.get());
            assertTrue(limiter.acquire(7L).isPresent(), "lease released after fallback");
        }
    }

    @Test
    void hallucinatedSourceIdFromPrimaryIsRejectedAndTriggersFallback() {
        FakeGateway primary = new FakeGateway(() -> valid("project:12", "task:999"));
        FakeGateway backup = new FakeGateway(() -> valid("task:5"));
        MentorBriefResponseDTO response = service(
            properties(true, true),
            new FakeContexts(Integer.MAX_VALUE),
            primary,
            backup,
            limiter()
        ).mentorBrief(actor(GlobalRole.MENTOR), 12, REQUEST);
        assertEquals("openrouter", response.provider());
        assertEquals(1, backup.calls.get());
    }

    @Test
    void hallucinatedSourceFromOnlyProviderIsAnError() {
        FakeGateway only = new FakeGateway(() -> valid("task:999"));
        ApiException error = assertThrows(ApiException.class, () ->
            service(properties(true, false), new FakeContexts(Integer.MAX_VALUE), only, only, limiter()).mentorBrief(
                actor(GlobalRole.MENTOR),
                12,
                REQUEST
            )
        );
        assertEquals("assistant.providerError", error.code());
    }

    @Test
    void questionWithoutAnySourceIsRejected() {
        FakeGateway only = new FakeGateway(() -> valid());
        assertThrows(ApiException.class, () ->
            service(properties(true, false), new FakeContexts(Integer.MAX_VALUE), only, only, limiter()).mentorBrief(
                actor(GlobalRole.MENTOR),
                12,
                REQUEST
            )
        );
    }

    @Test
    void mentorChangedWhileWaitingDiscardsTheProviderAnswer() {
        // checks: 1 pre-check, 2 snapshot, 3 before provider call, 4 after provider call -> revoked
        FakeContexts contexts = new FakeContexts(4);
        FakeGateway only = new FakeGateway(() -> valid("project:12"));
        ApiException error = assertThrows(ApiException.class, () ->
            service(properties(true, false), contexts, only, only, limiter()).mentorBrief(actor(GlobalRole.MENTOR), 12, REQUEST)
        );
        assertEquals(404, error.status().value());
        assertEquals(1, only.calls.get());
        assertEquals(4, contexts.checks);
    }

    @Test
    void revokedBeforeBackupAttemptNeverReachesOpenRouter() {
        // checks: 1 pre, 2 snapshot, 3 before primary, 4 after primary fails (no check), 4 = before backup -> revoked
        FakeContexts contexts = new FakeContexts(4);
        FakeGateway primary = new FakeGateway(() -> {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
        });
        FakeGateway backup = new FakeGateway(() -> valid("project:12"));
        assertThrows(ApiException.class, () ->
            service(properties(true, true), contexts, primary, backup, limiter()).mentorBrief(actor(GlobalRole.MENTOR), 12, REQUEST)
        );
        assertEquals(0, backup.calls.get());
    }

    @Test
    void studentIsForbiddenBeforeAnyProviderCall() {
        FakeGateway only = new FakeGateway(() -> valid("project:12"));
        ApiException error = assertThrows(ApiException.class, () ->
            service(properties(true, false), new FakeContexts(Integer.MAX_VALUE), only, only, limiter()).mentorBrief(
                actor(GlobalRole.STUDENT),
                12,
                REQUEST
            )
        );
        assertEquals(403, error.status().value());
        assertEquals(0, only.calls.get());
    }

    @Test
    void rateLimiterAllowsOnlyOneActiveBriefPerUser() {
        AssistantRateLimiter limiter = limiter();
        AssistantRateLimiter.Lease active = limiter.acquire(7L).orElseThrow();
        FakeGateway only = new FakeGateway(() -> valid("project:12"));
        try {
            ApiException error = assertThrows(ApiException.class, () ->
                service(properties(true, false), new FakeContexts(Integer.MAX_VALUE), only, only, limiter).mentorBrief(
                    actor(GlobalRole.MENTOR),
                    12,
                    REQUEST
                )
            );
            assertEquals("assistant.rateLimited", error.code());
            assertEquals(0, only.calls.get());
        } finally {
            active.close();
        }
    }

    @Test
    void missingLocaleAndUnconfiguredAssistantAreRejected() {
        FakeGateway only = new FakeGateway(() -> valid("project:12"));
        assertEquals(
            "request.invalid",
            assertThrows(ApiException.class, () ->
                service(properties(true, false), new FakeContexts(Integer.MAX_VALUE), only, only, limiter()).mentorBrief(
                    actor(GlobalRole.MENTOR),
                    12,
                    new MentorBriefRequest(null)
                )
            ).code()
        );
        assertEquals(
            "assistant.unavailable",
            assertThrows(ApiException.class, () ->
                service(new AssistantProperties(), new FakeContexts(Integer.MAX_VALUE), only, only, limiter()).mentorBrief(
                    actor(GlobalRole.MENTOR),
                    12,
                    REQUEST
                )
            ).code()
        );
    }
}
