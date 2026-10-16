package com.campusflow.team;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;

/** Focused validation of real response JSON against the relevant canonical OpenAPI schemas. */
final class CanonicalTeamResponseSchema {
    private static final Map<?, ?> SCHEMAS = readSchemas();

    private CanonicalTeamResponseSchema() {}

    static void validate(JsonNode response, String schemaName) {
        validateNode(response, schema(schemaName), schemaName);
    }

    private static Map<?, ?> readSchemas() {
        try (InputStream input = java.nio.file.Files.newInputStream(
            java.nio.file.Path.of("docs/api/campusflow.openapi.yaml"))) {
            Map<?, ?> document = new Yaml().load(input);
            return (Map<?, ?>) ((Map<?, ?>) document.get("components")).get("schemas");
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Cannot read canonical OpenAPI", error);
        }
    }

    private static Map<?, ?> schema(String name) {
        Map<?, ?> definition = (Map<?, ?>) SCHEMAS.get(name);
        assertThat(definition).as("canonical schema %s", name).isNotNull();
        return definition;
    }

    private static void validateNode(JsonNode value, Map<?, ?> definition, String path) {
        Object reference = definition.get("$ref");
        if (reference != null) {
            String prefix = "#/components/schemas/";
            assertThat(reference.toString()).as(path + " reference").startsWith(prefix);
            validateNode(value, schema(reference.toString().substring(prefix.length())), path);
            return;
        }
        assertThat(value).as(path + " must be present and non-null").isNotNull();
        assertThat(value.isNull()).as(path + " must not be JSON null").isFalse();
        Object type = definition.get("type");
        if ("object".equals(type)) {
            assertThat(value.isObject()).as(path + " object").isTrue();
            Map<?, ?> properties = (Map<?, ?>) definition.get("properties");
            List<?> required = (List<?>) definition.get("required");
            if (required != null) for (Object field : required)
                assertThat(value.has(field.toString())).as(path + "." + field + " required").isTrue();
            for (var property : value.properties()) {
                Object child = properties.get(property.getKey());
                if (child == null) {
                    assertThat(definition.get("additionalProperties"))
                        .as(path + "." + property.getKey() + " undeclared").isEqualTo(Boolean.TRUE);
                } else validateNode(property.getValue(), (Map<?, ?>) child, path + "." + property.getKey());
            }
        } else if ("array".equals(type)) {
            assertThat(value.isArray()).as(path + " array").isTrue();
            Map<?, ?> item = (Map<?, ?>) definition.get("items");
            for (JsonNode element : value) validateNode(element, item, path + "[]");
        } else if ("integer".equals(type)) {
            assertThat(value.isIntegralNumber()).as(path + " integer").isTrue();
            if (definition.get("minimum") instanceof Number minimum)
                assertThat(value.asLong()).as(path + " minimum").isGreaterThanOrEqualTo(minimum.longValue());
        } else if ("string".equals(type)) {
            assertThat(value.isString()).as(path + " string").isTrue();
            if ("date-time".equals(definition.get("format"))) {
                OffsetDateTime parsed = OffsetDateTime.parse(value.asText());
                assertThat(parsed.getOffset()).as(path + " UTC offset").isEqualTo(ZoneOffset.UTC);
            }
        } else {
            throw new AssertionError("Unsupported canonical schema type at " + path + ": " + type);
        }
        if (definition.get("enum") instanceof List<?> allowed)
            assertThat(allowed.contains(value.asText())).as(path + " enum").isTrue();
    }
}
