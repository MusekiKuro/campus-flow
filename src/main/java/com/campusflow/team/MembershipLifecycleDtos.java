package com.campusflow.team;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.std.StdDeserializer;

record LeadershipTransferRequest(@NotNull @Positive @JsonDeserialize(using = StrictLifecycleLong.class) Long successorId,
                                 @NotNull @PositiveOrZero @JsonDeserialize(using = StrictLifecycleLong.class) Long expectedVersion) {}
record TeamClosureRequest(@NotNull @PositiveOrZero @JsonDeserialize(using = StrictLifecycleLong.class) Long expectedVersion) {}
record ClosedTeamDTO(Long id, String name, String description,
                     @JsonInclude(JsonInclude.Include.NON_NULL) Long leaderId, int memberCount, Long version,
                     Instant createdAt, Instant closedAt) {
    static ClosedTeamDTO from(TeamDTO team) {
        return new ClosedTeamDTO(team.id(), team.name(), team.description(), team.leaderId(), team.memberCount(),
            team.version(), team.createdAt(), team.closedAt());
    }
}

final class StrictLifecycleLong extends StdDeserializer<Long> {
    StrictLifecycleLong() { super(Long.class); }

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
        if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT)
            return context.reportInputMismatch(Long.class, "An integer JSON number is required");
        return parser.getLongValue();
    }
}
