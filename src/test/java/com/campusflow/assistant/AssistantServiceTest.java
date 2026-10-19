package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.campusflow.access.Actor;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.shared.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AssistantServiceTest {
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
        RecheckingContextService() { super(null, null, null, null, null); }
        @Override AssistantSnapshot snapshot(Actor actor, long projectId, AssistantChatRequest request) {
            return new AssistantSnapshot(projectId, Instant.parse("2026-10-18T00:00:00Z"), "{}", false, Map.of());
        }
        @Override void recheck(Actor actor, long projectId) {
            checks++;
            if (checks == 3) throw ApiException.unauthorized();
        }
    }
}
