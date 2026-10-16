package com.campusflow.discussion;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/** Accept only integer JSON tokens for discussion IDs and optimistic versions. */
public final class StrictDiscussionJsonLong extends StdDeserializer<Long> {
    public StrictDiscussionJsonLong() { super(Long.class); }

    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
        if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            return context.reportInputMismatch(Long.class, "An integer JSON number is required");
        }
        return parser.getLongValue();
    }
}
