package com.campusflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ApiProblemAdviceTest {

    private final ApiProblemAdvice advice = new ApiProblemAdvice();

    @Test
    void inaccessibleObjectIsAStable404WithCorrelationId() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UUID id = UUID.randomUUID();
        request.addHeader("X-Correlation-ID", id.toString());
        var response = advice.domainError(ApiException.notFound(), request);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody()).isEqualTo(
            new ApiProblem(404, "resource.notFound", java.util.Map.of(), java.util.List.of(), id.toString())
        );
        assertThat(response.getHeaders().getFirst("X-Correlation-ID")).isEqualTo(id.toString());
    }

    @Test
    void unexpectedErrorDoesNotExposeInternalMessage() {
        var response = advice.unexpected(new IllegalStateException("secret path and database details"), new MockHttpServletRequest());
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().code()).isEqualTo("internal.error");
        assertThat(response.getBody().toString()).doesNotContain("secret path", "database details");
        assertThat(UUID.fromString(response.getBody().correlationId())).isNotNull();
    }
}
