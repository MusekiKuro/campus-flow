package com.campusflow.discussion;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/** Reject strings and numeric coercions for the problem flag switch. */
public final class StrictDiscussionJsonBoolean extends StdDeserializer<Boolean> {
    public StrictDiscussionJsonBoolean() { super(Boolean.class); }

    @Override
    public Boolean deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
        if (parser.currentToken() == JsonToken.VALUE_TRUE) return true;
        if (parser.currentToken() == JsonToken.VALUE_FALSE) return false;
        return context.reportInputMismatch(Boolean.class, "A boolean JSON value is required");
    }
}
