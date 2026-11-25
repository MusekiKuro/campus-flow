package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void rejectsOversizeForLeadingZeroAndOtherAcceptedProjectIdSpellings() throws Exception {
        var filter = new AssistantBodyLimitFilter(new ObjectMapper());
        for (String id : new String[] { "1", "01", "+1", "0001" }) {
            String path = "/api/projects/" + id + "/assistant/chat";
            var request = new MockHttpServletRequest("POST", path) {
                @Override
                public long getContentLengthLong() {
                    return 128 * 1024 + 1;
                }
            };
            request.setServletPath(path);
            var response = new MockHttpServletResponse();
            boolean[] reached = { false };
            filter.doFilter(request, response, (req, res) -> reached[0] = true);
            assertEquals(400, response.getStatus(), path);
            assertFalse(reached[0], path);
        }
    }

    @Test
    void rejectsOversizeWhenRawPathIsEncodedOrApplicationHasContextPath() throws Exception {
        var filter = new AssistantBodyLimitFilter(new ObjectMapper());
        var request = new MockHttpServletRequest("POST", "/campus/api/projects/%30%31/ass%69stant/chat") {
            @Override
            public long getContentLengthLong() {
                return 128 * 1024 + 1;
            }
        };
        request.setContextPath("/campus");
        request.setServletPath("/api/projects/01/assistant/chat");
        var response = new MockHttpServletResponse();
        boolean[] reached = { false };
        filter.doFilter(request, response, (req, res) -> reached[0] = true);
        assertEquals(400, response.getStatus());
        assertFalse(reached[0]);
    }

    @Test
    void limitsChunkedBodyForAnAlternateProjectId() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/projects/01/assistant/chat") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setServletPath("/api/projects/01/assistant/chat");
        request.setContent("x".repeat(128 * 1024 + 1).getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        new AssistantBodyLimitFilter(new ObjectMapper()).doFilter(request, response, (req, res) ->
            ((jakarta.servlet.http.HttpServletRequest) req).getInputStream().readAllBytes()
        );
        assertEquals(400, response.getStatus());
    }

    @Test
    void limitsReaderBodyForAnAlternateProjectId() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/projects/01/assistant/chat") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setServletPath("/api/projects/01/assistant/chat");
        request.setContent("x".repeat(128 * 1024 + 1).getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        new AssistantBodyLimitFilter(new ObjectMapper()).doFilter(request, response, (req, res) -> {
            var reader = ((jakarta.servlet.http.HttpServletRequest) req).getReader();
            while (reader.read() != -1) {
                /* Consume until the byte limit rejects the input. */
            }
        });
        assertEquals(400, response.getStatus());
    }

    @Test
    void allowsBoundarySizeAndDoesNotInterceptOtherRoutes() throws Exception {
        var filter = new AssistantBodyLimitFilter(new ObjectMapper());
        for (String path : new String[] { "/api/projects/01/assistant/chat", "/api/projects/01/assistant/status" }) {
            var request = new MockHttpServletRequest("POST", path);
            request.setServletPath(path);
            request.setContent("x".repeat(128 * 1024).getBytes(StandardCharsets.UTF_8));
            var response = new MockHttpServletResponse();
            boolean[] reached = { false };
            filter.doFilter(request, response, (req, res) -> {
                assertEquals(128 * 1024, ((jakarta.servlet.http.HttpServletRequest) req).getInputStream().readAllBytes().length);
                reached[0] = true;
            });
            assertEquals(200, response.getStatus());
            assertTrue(reached[0]);
        }
        var other = new MockHttpServletRequest("POST", "/api/projects/01/assistant/status") {
            @Override
            public long getContentLengthLong() {
                return 128 * 1024 + 1;
            }
        };
        other.setServletPath("/api/projects/01/assistant/status");
        var otherResponse = new MockHttpServletResponse();
        boolean[] otherReached = { false };
        filter.doFilter(other, otherResponse, (req, res) -> otherReached[0] = true);
        assertEquals(200, otherResponse.getStatus());
        assertTrue(otherReached[0]);
    }

    @Test
    void rejectsDeclaredOversizeBeforeInvokingHandler() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/projects/12/assistant/chat") {
            @Override
            public long getContentLengthLong() {
                return 128 * 1024 + 1;
            }
        };
        var response = new MockHttpServletResponse();
        boolean[] handlerReached = { false };

        new AssistantBodyLimitFilter(new ObjectMapper()).doFilter(
            request,
            response,
            (wrappedRequest, wrappedResponse) -> handlerReached[0] = true
        );

        assertEquals(400, response.getStatus());
        assertEquals("request.invalid", new ObjectMapper().readTree(response.getContentAsByteArray()).path("code").asString());
        assertFalse(handlerReached[0]);
    }

    @Test
    void rejectsOversizedChunkedBodyByCountingBytesRead() throws Exception {
        var filter = new AssistantBodyLimitFilter(new ObjectMapper());
        var request = new MockHttpServletRequest("POST", "/api/projects/12/assistant/chat") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent("x".repeat(129 * 1024).getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        FilterChain chain = (wrappedRequest, wrappedResponse) ->
            ((jakarta.servlet.http.HttpServletRequest) wrappedRequest).getInputStream().readAllBytes();

        filter.doFilter(request, response, chain);

        assertEquals(400, response.getStatus());
        assertEquals("request.invalid", new ObjectMapper().readTree(response.getContentAsByteArray()).path("code").asString());
    }

    @Test
    void closesSlowBodyReadAtItsDeadline() throws Exception {
        CountDownLatch closed = new CountDownLatch(1);
        var request = new MockHttpServletRequest("POST", "/api/projects/12/assistant/chat") {
            @Override
            public ServletInputStream getInputStream() {
                return new ServletInputStream() {
                    @Override
                    public int read() throws IOException {
                        try {
                            closed.await();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IOException(interrupted);
                        }
                        throw new IOException("closed by deadline");
                    }

                    @Override
                    public void close() {
                        closed.countDown();
                    }

                    @Override
                    public boolean isFinished() {
                        return false;
                    }

                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public void setReadListener(ReadListener listener) {}
                };
            }
        };
        var response = new MockHttpServletResponse();
        FilterChain chain = (wrappedRequest, wrappedResponse) ->
            ((jakarta.servlet.http.HttpServletRequest) wrappedRequest).getInputStream().readAllBytes();

        new AssistantBodyLimitFilter(new ObjectMapper(), Duration.ofMillis(100)).doFilter(request, response, chain);

        assertEquals(400, response.getStatus());
    }
}
