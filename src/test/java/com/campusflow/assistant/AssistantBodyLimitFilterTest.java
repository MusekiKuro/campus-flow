package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

class AssistantBodyLimitFilterTest {
    @Test
    void rejectsDeclaredOversizeBeforeInvokingHandler() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/projects/12/assistant/chat") {
            @Override public long getContentLengthLong() { return 128 * 1024 + 1; }
        };
        var response = new MockHttpServletResponse();
        boolean[] handlerReached = { false };

        new AssistantBodyLimitFilter(new ObjectMapper()).doFilter(request, response,
            (wrappedRequest, wrappedResponse) -> handlerReached[0] = true);

        assertEquals(400, response.getStatus());
        assertEquals("request.invalid", new ObjectMapper().readTree(response.getContentAsByteArray()).path("code").asString());
        assertFalse(handlerReached[0]);
    }

    @Test
    void rejectsOversizedChunkedBodyByCountingBytesRead() throws Exception {
        var filter = new AssistantBodyLimitFilter(new ObjectMapper());
        var request = new MockHttpServletRequest("POST", "/api/projects/12/assistant/chat") {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContent("x".repeat(129 * 1024).getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        FilterChain chain = (wrappedRequest, wrappedResponse) -> ((jakarta.servlet.http.HttpServletRequest) wrappedRequest)
            .getInputStream().readAllBytes();

        filter.doFilter(request, response, chain);

        assertEquals(400, response.getStatus());
        assertEquals("request.invalid", new ObjectMapper().readTree(response.getContentAsByteArray()).path("code").asString());
    }

    @Test
    void closesSlowBodyReadAtItsDeadline() throws Exception {
        CountDownLatch closed = new CountDownLatch(1);
        var request = new MockHttpServletRequest("POST", "/api/projects/12/assistant/chat") {
            @Override public ServletInputStream getInputStream() {
                return new ServletInputStream() {
                    @Override public int read() throws IOException {
                        try { closed.await(); } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt(); throw new IOException(interrupted);
                        }
                        throw new IOException("closed by deadline");
                    }
                    @Override public void close() { closed.countDown(); }
                    @Override public boolean isFinished() { return false; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) {}
                };
            }
        };
        var response = new MockHttpServletResponse();
        FilterChain chain = (wrappedRequest, wrappedResponse) -> ((jakarta.servlet.http.HttpServletRequest) wrappedRequest)
            .getInputStream().readAllBytes();

        new AssistantBodyLimitFilter(new ObjectMapper(), Duration.ofMillis(100)).doFilter(request, response, chain);

        assertEquals(400, response.getStatus());
    }
}
