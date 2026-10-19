package com.campusflow.assistant;

import com.campusflow.access.Actor;
import com.campusflow.shared.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class AssistantService {
    private final AssistantProperties properties;
    private final AssistantContextService contexts;
    private final AssistantGateway gateway;
    private final AssistantRateLimiter limiter;
    private final AssistantRequestValidator validator = new AssistantRequestValidator();

    AssistantService(AssistantProperties properties, AssistantContextService contexts, AssistantGateway gateway,
                     AssistantRateLimiter limiter) {
        this.properties = properties; this.contexts = contexts; this.gateway = gateway; this.limiter = limiter;
    }

    AssistantStatusDTO status(Actor actor, long projectId) {
        contexts.recheck(actor, projectId);
        return new AssistantStatusDTO(properties.configured(), "inception", properties.getModel());
    }

    AssistantChatResponse chat(Actor actor, long projectId, AssistantChatRequest request) {
        validator.validate(request);
        contexts.recheck(actor, projectId);
        if (!properties.configured()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "assistant.unavailable");
        AssistantRateLimiter.Lease lease = limiter.acquire(actor.userId())
            .orElseThrow(() -> new ApiException(HttpStatus.TOO_MANY_REQUESTS, "assistant.rateLimited"));
        try (lease) {
            AssistantSnapshot snapshot = contexts.snapshot(actor, projectId, request);
            contexts.recheck(actor, projectId);
            AssistantGateway.Result result = gateway.complete(snapshot.context() + (snapshot.contextLimited()
                ? "\nCONTEXT_LIMITED: true. Explicitly explain that some information is omitted."
                : "\nCONTEXT_LIMITED: false."), request);
            contexts.recheck(actor, projectId);
            List<AssistantSourceDTO> sources = result.sourceIds().stream().map(snapshot.sources()::get).toList();
            if (sources.stream().anyMatch(java.util.Objects::isNull)) throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
            return new AssistantChatResponse(result.answer(), sources, snapshot.contextLimited(), snapshot.asOf(), properties.getModel());
        }
    }
}
