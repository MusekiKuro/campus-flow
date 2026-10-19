package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.Test;

class AssistantServiceTest {
    @Test
    void usesOpenRouterAfterPrimaryRateLimitWithOneLeaseAndReportsSuccessfulRoute() {
        AssistantProperties properties = properties(true, true);
        var contexts = new RecheckingContextService(Integer.MAX_VALUE);
        AtomicInteger attempts = new AtomicInteger();
        AssistantGateway gateway = (context, request) -> {
            if (attempts.incrementAndGet() == 1) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "assistant.rateLimited");
            return new AssistantGateway.Result("Backup answer", java.util.List.of());
        };
        AssistantRateLimiter limiter = limiter();
        AssistantService service = new AssistantService(properties, contexts, gateway, limiter);
        Actor actor = actor();

        AssistantChatResponse response = service.chat(actor, 12, request());

        assertEquals("Backup answer", response.answer());
        assertEquals("openrouter/free", response.model());
        assertEquals(2, attempts.get());
        try (AssistantRateLimiter.Lease next = limiter.acquire(actor.userId()).orElseThrow()) {
            assertEquals(4, contexts.checks);
        }
    }

    @Test
    void usesOpenRouterAsFirstRouteWhenOnlyItsKeyExists() {
        AssistantProperties properties = properties(false, true);
        var contexts = new RecheckingContextService(Integer.MAX_VALUE);
        AssistantService service = new AssistantService(properties, contexts,
            (context, request) -> new AssistantGateway.Result("Direct answer", java.util.List.of()), limiter());

        AssistantStatusDTO status = service.status(actor(), 12);
        AssistantChatResponse response = service.chat(actor(), 12, request());

        assertEquals(true, status.enabled());
        assertEquals("openrouter", status.provider());
        assertEquals("openrouter/free", status.model());
        assertEquals("Direct answer", response.answer());
        assertEquals("openrouter/free", response.model());
    }

    @Test
    void secondProviderFailureNeverStartsAThirdAttempt() {
        AssistantProperties properties = properties(true, true);
        AtomicInteger attempts = new AtomicInteger();
        AssistantGateway gateway = (context, request) -> {
            attempts.incrementAndGet();
            throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
        };
        AssistantService service = new AssistantService(properties, new RecheckingContextService(Integer.MAX_VALUE), gateway, limiter());

        ApiException error = assertThrows(ApiException.class, () -> service.chat(actor(), 12, request()));

        assertEquals("assistant.providerError", error.code());
        assertEquals(2, attempts.get());
    }

    @Test
    void primarySuccessKeepsItsModelAndDoesNotCallBackup() {
        AssistantProperties properties = properties(true, true);
        AtomicInteger backupCalls = new AtomicInteger();
        AssistantService service = new AssistantService(properties, new RecheckingContextService(Integer.MAX_VALUE),
            (context, request) -> new AssistantGateway.Result("Primary answer", java.util.List.of()),
            (context, request) -> { backupCalls.incrementAndGet(); return new AssistantGateway.Result("Wrong answer", java.util.List.of()); },
            limiter());

        AssistantChatResponse response = service.chat(actor(), 12, request());

        assertEquals("Primary answer", response.answer());
        assertEquals("mercury-2.5", response.model());
        assertEquals(0, backupCalls.get());
    }

    @Test
    void invalidPrimarySourceAndProviderFailuresUseOneBackupAttempt() {
        for (String code : java.util.List.of("assistant.providerError", "assistant.timeout", "invalid-source")) {
            AssistantProperties properties = properties(true, true);
            AtomicInteger backupCalls = new AtomicInteger();
            AssistantGateway primary = (context, request) -> {
                if ("invalid-source".equals(code)) return new AssistantGateway.Result("Untrusted source", java.util.List.of("other:1"));
                throw new ApiException("assistant.timeout".equals(code) ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY, code);
            };
            AssistantGateway backup = (context, request) -> {
                backupCalls.incrementAndGet();
                return new AssistantGateway.Result("Backup answer", java.util.List.of());
            };
            AssistantService service = new AssistantService(properties, new RecheckingContextService(Integer.MAX_VALUE),
                primary, backup, limiter());

            assertEquals("openrouter/free", service.chat(actor(), 12, request()).model());
            assertEquals(1, backupCalls.get());
        }
    }

    @Test
    void revokedAccessBeforeBackupPreventsSendingToIt() {
        AssistantProperties properties = properties(true, true);
        AtomicInteger backupCalls = new AtomicInteger();
        AssistantService service = new AssistantService(properties, new RecheckingContextService(3),
            (context, request) -> { throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError"); },
            (context, request) -> { backupCalls.incrementAndGet(); return new AssistantGateway.Result("Unsafe", java.util.List.of()); },
            limiter());

        ApiException failure = assertThrows(ApiException.class, () -> service.chat(actor(), 12, request()));

        assertEquals("session.invalid", failure.code());
        assertEquals(0, backupCalls.get());
    }

    @Test
    void localLimitAndInvalidInputDoNotReachEitherProvider() {
        AssistantProperties properties = properties(true, true);
        AtomicInteger providerCalls = new AtomicInteger();
        AssistantGateway gateway = (context, request) -> {
            providerCalls.incrementAndGet(); return new AssistantGateway.Result("Unsafe", java.util.List.of());
        };
        AssistantRateLimiter limiter = limiter();
        Actor actor = actor();
        AssistantService service = new AssistantService(properties, new RecheckingContextService(Integer.MAX_VALUE),
            gateway, gateway, limiter);

        try (AssistantRateLimiter.Lease active = limiter.acquire(actor.userId()).orElseThrow()) {
            ApiException limited = assertThrows(ApiException.class, () -> service.chat(actor, 12, request()));
            assertEquals(429, limited.status().value());
        }
        assertThrows(ApiException.class, () -> service.chat(actor, 12, new AssistantChatRequest(" ", AssistantLocale.en, null)));
        assertEquals(0, providerCalls.get());
    }

    @Test
    void interruptedPrimaryNeverStartsBackup() {
        AssistantProperties properties = properties(true, true);
        AtomicInteger backupCalls = new AtomicInteger();
        AssistantService service = new AssistantService(properties, new RecheckingContextService(Integer.MAX_VALUE),
            (context, request) -> {
                Thread.currentThread().interrupt();
                throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "assistant.timeout");
            },
            (context, request) -> { backupCalls.incrementAndGet(); return new AssistantGateway.Result("Unsafe", java.util.List.of()); },
            limiter());

        try {
            assertThrows(ApiException.class, () -> service.chat(actor(), 12, request()));
            assertEquals(0, backupCalls.get());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void disabledOrUnconfiguredAssistantDoesNotReachProviders() {
        AssistantProperties properties = properties(false, false);
        AtomicInteger providerCalls = new AtomicInteger();
        AssistantGateway gateway = (context, request) -> {
            providerCalls.incrementAndGet(); return new AssistantGateway.Result("Unsafe", java.util.List.of());
        };
        AssistantService service = new AssistantService(properties, new RecheckingContextService(Integer.MAX_VALUE),
            gateway, gateway, limiter());
        assertFalse(service.status(actor(), 12).enabled());
        assertEquals("assistant.unavailable", assertThrows(ApiException.class, () -> service.chat(actor(), 12, request())).code());
        properties.setApiKey("inception-test");
        properties.setEnabled(false);
        assertFalse(service.status(actor(), 12).enabled());
        assertEquals("assistant.unavailable", assertThrows(ApiException.class, () -> service.chat(actor(), 12, request())).code());
        properties.setApiKey("");
        properties.setOpenrouterApiKey("openrouter-test");
        AssistantStatusDTO disabledOpenRouter = service.status(actor(), 12);
        assertFalse(disabledOpenRouter.enabled());
        assertEquals("openrouter", disabledOpenRouter.provider());
        assertEquals("openrouter/free", disabledOpenRouter.model());
        assertEquals(0, providerCalls.get());
    }

    private static AssistantProperties properties(boolean inception, boolean openRouter) {
        AssistantProperties properties = new AssistantProperties();
        properties.setEnabled(true);
        if (inception) properties.setApiKey("inception-test");
        if (openRouter) new Binder(new MapConfigurationPropertySource(Map.of(
            "campusflow.assistant.openrouter-api-key", "openrouter-test")))
            .bind("campusflow.assistant", Bindable.ofInstance(properties));
        return properties;
    }

    private static AssistantRateLimiter limiter() {
        return new AssistantRateLimiter(Clock.fixed(Instant.parse("2026-10-18T00:00:00Z"), ZoneOffset.UTC));
    }

    private static Actor actor() { return new Actor(7L, GlobalRole.STUDENT, UUID.randomUUID()); }
    private static AssistantChatRequest request() { return new AssistantChatRequest("Question", AssistantLocale.en, null); }

    @Test
    void discardsProviderAnswerIfCurrentSessionOrProjectAccessWasRevokedInFlight() {
        AssistantProperties properties = new AssistantProperties(); properties.setEnabled(true); properties.setApiKey("test");
        var contexts = new RecheckingContextService();
        int[] providerCalls = {0};
        AssistantGateway gateway = (context, request) -> { providerCalls[0]++; return new AssistantGateway.Result("Answer", java.util.List.of()); };
        AssistantRateLimiter limiter = new AssistantRateLimiter(Clock.fixed(Instant.parse("2026-10-18T00:00:00Z"), ZoneOffset.UTC));
        AssistantService service = new AssistantService(properties, contexts, gateway, limiter);
        Actor actor = new Actor(7L, GlobalRole.STUDENT, UUID.randomUUID());
        AssistantChatRequest request = new AssistantChatRequest("Question", AssistantLocale.en, null);

        assertThrows(ApiException.class, () -> service.chat(actor, 12, request));
        assertEquals(1, providerCalls[0]);
        assertEquals(3, contexts.checks);
    }

    private static final class RecheckingContextService extends AssistantContextService {
        private int checks;
        private final int revokeAt;
        RecheckingContextService() { this(3); }
        RecheckingContextService(int revokeAt) { super(null, null, null, null, null); this.revokeAt = revokeAt; }
        @Override AssistantSnapshot snapshot(Actor actor, long projectId, AssistantChatRequest request) {
            return new AssistantSnapshot(projectId, Instant.parse("2026-10-18T00:00:00Z"), "{}", false, Map.of());
        }
        @Override void recheck(Actor actor, long projectId) {
            checks++;
            if (checks == revokeAt) throw ApiException.unauthorized();
        }
    }
}
