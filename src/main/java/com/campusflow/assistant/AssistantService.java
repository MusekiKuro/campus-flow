package com.campusflow.assistant;

import com.campusflow.access.Actor;
import com.campusflow.shared.ApiException;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class AssistantService {

    private final AssistantProperties properties;
    private final AssistantContextService contexts;
    private final AssistantGateway inceptionGateway;
    private final AssistantGateway openrouterGateway;
    private final AssistantRateLimiter limiter;
    private final MentorBriefContextService briefContexts;
    private final AssistantRequestValidator validator = new AssistantRequestValidator();

    @Autowired
    AssistantService(
        AssistantProperties properties,
        AssistantContextService contexts,
        InceptionAssistantGateway inceptionGateway,
        OpenRouterAssistantGateway openrouterGateway,
        AssistantRateLimiter limiter,
        MentorBriefContextService briefContexts
    ) {
        this(properties, contexts, (AssistantGateway) inceptionGateway, openrouterGateway, limiter, briefContexts);
    }

    AssistantService(
        AssistantProperties properties,
        AssistantContextService contexts,
        AssistantGateway inceptionGateway,
        AssistantGateway openrouterGateway,
        AssistantRateLimiter limiter
    ) {
        this(properties, contexts, inceptionGateway, openrouterGateway, limiter, null);
    }

    AssistantService(
        AssistantProperties properties,
        AssistantContextService contexts,
        AssistantGateway inceptionGateway,
        AssistantGateway openrouterGateway,
        AssistantRateLimiter limiter,
        MentorBriefContextService briefContexts
    ) {
        this.properties = properties;
        this.contexts = contexts;
        this.inceptionGateway = inceptionGateway;
        this.openrouterGateway = openrouterGateway;
        this.limiter = limiter;
        this.briefContexts = briefContexts;
    }

    AssistantService(
        AssistantProperties properties,
        AssistantContextService contexts,
        AssistantGateway gateway,
        AssistantRateLimiter limiter
    ) {
        this(properties, contexts, gateway, gateway, limiter);
    }

    AssistantStatusDTO status(Actor actor, long projectId) {
        contexts.recheck(actor, projectId);
        if (properties.hasInceptionKey()) return new AssistantStatusDTO(properties.isEnabled(), "inception", properties.getModel());
        if (properties.hasOpenrouterKey()) return new AssistantStatusDTO(
            properties.isEnabled(),
            "openrouter",
            properties.getOpenrouterModel()
        );
        return new AssistantStatusDTO(false, "inception", properties.getModel());
    }

    AssistantChatResponse chat(Actor actor, long projectId, AssistantChatRequest request) {
        validator.validate(request);
        contexts.recheck(actor, projectId);
        if (!properties.configured()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "assistant.unavailable");
        AssistantRateLimiter.Lease lease = limiter
            .acquire(actor.userId())
            .orElseThrow(() -> new ApiException(HttpStatus.TOO_MANY_REQUESTS, "assistant.rateLimited"));
        try (lease) {
            AssistantSnapshot snapshot = contexts.snapshot(actor, projectId, request);
            String context =
                snapshot.context() +
                (snapshot.contextLimited()
                    ? "\nCONTEXT_LIMITED: true. Explicitly explain that some information is omitted."
                    : "\nCONTEXT_LIMITED: false.");
            if (!properties.inceptionConfigured()) return attempt(
                actor,
                projectId,
                request,
                snapshot,
                context,
                openrouterGateway,
                properties.getOpenrouterModel()
            );
            try {
                return attempt(actor, projectId, request, snapshot, context, inceptionGateway, properties.getModel());
            } catch (ApiException failure) {
                if (
                    !properties.openrouterConfigured() || !providerFailure(failure) || Thread.currentThread().isInterrupted()
                ) throw failure;
                return attempt(actor, projectId, request, snapshot, context, openrouterGateway, properties.getOpenrouterModel());
            }
        }
    }

    MentorBriefResponseDTO mentorBrief(Actor actor, long projectId, MentorBriefRequest request) {
        if (request == null || request.locale() == null) throw AssistantRequestValidator.invalid();
        briefContexts.recheck(actor, projectId);
        if (!properties.configured()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "assistant.unavailable");
        AssistantRateLimiter.Lease lease = limiter
            .acquire(actor.userId())
            .orElseThrow(() -> new ApiException(HttpStatus.TOO_MANY_REQUESTS, "assistant.rateLimited"));
        try (lease) {
            AssistantSnapshot snapshot = briefContexts.snapshot(actor, projectId);
            String context =
                snapshot.context() +
                (snapshot.contextLimited()
                    ? "\nCONTEXT_LIMITED: true. Explicitly explain that some information is omitted."
                    : "\nCONTEXT_LIMITED: false.");
            if (!properties.inceptionConfigured()) return briefAttempt(
                actor,
                projectId,
                request,
                snapshot,
                context,
                openrouterGateway,
                "openrouter",
                properties.getOpenrouterModel()
            );
            try {
                return briefAttempt(actor, projectId, request, snapshot, context, inceptionGateway, "inception", properties.getModel());
            } catch (ApiException failure) {
                if (
                    !properties.openrouterConfigured() || !providerFailure(failure) || Thread.currentThread().isInterrupted()
                ) throw failure;
                return briefAttempt(
                    actor,
                    projectId,
                    request,
                    snapshot,
                    context,
                    openrouterGateway,
                    "openrouter",
                    properties.getOpenrouterModel()
                );
            }
        }
    }

    private MentorBriefResponseDTO briefAttempt(
        Actor actor,
        long projectId,
        MentorBriefRequest request,
        AssistantSnapshot snapshot,
        String context,
        AssistantGateway gateway,
        String provider,
        String model
    ) {
        briefContexts.recheck(actor, projectId);
        if (Thread.currentThread().isInterrupted()) throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "assistant.timeout");
        AssistantGateway.BriefResult result = gateway.completeBrief(context, request.locale());
        briefContexts.recheck(actor, projectId);
        if (
            result == null || result.questions() == null || result.questions().size() < 3 || result.questions().size() > 5
        ) throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
        List<MentorBriefResponseDTO.SuggestedQuestionDTO> questions = result
            .questions()
            .stream()
            .map(question -> {
                List<AssistantSourceDTO> sources = question.sourceIds().stream().map(snapshot.sources()::get).toList();
                if (sources.isEmpty() || sources.stream().anyMatch(Objects::isNull)) throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "assistant.providerError"
                );
                return new MentorBriefResponseDTO.SuggestedQuestionDTO(question.question(), sources);
            })
            .toList();
        return new MentorBriefResponseDTO(
            result.summary(),
            result.risksAndReturns(),
            result.teamBalance(),
            questions,
            snapshot.contextLimited(),
            snapshot.asOf(),
            provider,
            model
        );
    }

    private AssistantChatResponse attempt(
        Actor actor,
        long projectId,
        AssistantChatRequest request,
        AssistantSnapshot snapshot,
        String context,
        AssistantGateway gateway,
        String model
    ) {
        contexts.recheck(actor, projectId);
        if (Thread.currentThread().isInterrupted()) throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "assistant.timeout");
        AssistantGateway.Result result = gateway.complete(context, request);
        contexts.recheck(actor, projectId);
        List<AssistantSourceDTO> sources = result.sourceIds().stream().map(snapshot.sources()::get).toList();
        if (sources.stream().anyMatch(Objects::isNull)) throw new ApiException(HttpStatus.BAD_GATEWAY, "assistant.providerError");
        return new AssistantChatResponse(result.answer(), sources, snapshot.contextLimited(), snapshot.asOf(), model);
    }

    private static boolean providerFailure(ApiException failure) {
        return (
            "assistant.rateLimited".equals(failure.code()) ||
            "assistant.providerError".equals(failure.code()) ||
            "assistant.timeout".equals(failure.code())
        );
    }
}
