package com.campusflow.project;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/** Prevent Jackson from coercing strings or truncating fractional rubric scores. */
public final class StrictJsonInteger extends StdDeserializer<Integer> {
    public StrictJsonInteger() { super(Integer.class); }

    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
        if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            return context.reportInputMismatch(Integer.class, "An integer JSON number is required");
        }
        return parser.getIntValue();
    }
}
