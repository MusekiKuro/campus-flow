package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.campusflow.shared.ApiException;
import java.io.ByteArrayInputStream;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class InceptionAssistantGatewayTest {
    private final InceptionAssistantGateway gateway = new InceptionAssistantGateway(new AssistantProperties(), new ObjectMapper());
    private HttpServer server;

    @org.junit.jupiter.api.AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test
    void parsesOnlyAWellFormedStructuredAnswer() {
        AssistantGateway.Result result = gateway.parse("""
            {"choices":[{"finish_reason":"stop","message":{"content":"{\\"answer\\":\\"Project is on track.\\",\\"sourceIds\\":[\\"project:12\\"]}"}}]}
            """.getBytes(StandardCharsets.UTF_8));
        assertEquals("Project is on track.", result.answer());
        assertEquals(java.util.List.of("project:12"), result.sourceIds());
    }

    @Test
    void rejectsTruncatedResponsesAndDuplicateCitations() {
        assertThrows(ApiException.class, () -> gateway.parse("""
            {"choices":[{"finish_reason":"length","message":{"content":"{}"}}]}
            """.getBytes(StandardCharsets.UTF_8)));
        assertThrows(ApiException.class, () -> gateway.parse("""
            {"choices":[{"finish_reason":"stop","message":{"content":"{\\"answer\\":\\"Answer\\",\\"sourceIds\\":[\\"project:12\\",\\"project:12\\"]}"}}]}
            """.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void boundsTheActualProviderBodyBytes() {
        byte[] large = new byte[65 * 1024];
        assertThrows(ApiException.class, () -> InceptionAssistantGateway.readBounded(new ByteArrayInputStream(large), -1));
    }

    @Test
    void mapsProviderRateLimitWithoutExposingBodyOrRetrying() throws Exception {
        AtomicInteger providerCalls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            providerCalls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(429, 0);
            try {
                exchange.getResponseBody().write("private upstream detail: secret-token-like-value".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                Thread.sleep(1000);
            } catch (java.io.IOException ignored) {
                // The gateway should close the response body without waiting for the provider to finish.
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            try { exchange.close(); } catch (RuntimeException ignored) { }
        });
        server.start();

        long started = System.nanoTime();
        ApiException error = assertThrows(ApiException.class, () -> gateway(Duration.ofMillis(300)).complete("{}",
            new AssistantChatRequest("Question", AssistantLocale.en, null)));

        assertEquals(429, error.status().value());
        assertEquals("assistant.rateLimited", error.code());
        org.junit.jupiter.api.Assertions.assertEquals("assistant.rateLimited", error.getMessage());
        org.junit.jupiter.api.Assertions.assertFalse(error.getMessage().contains("secret-token-like-value"));
        org.junit.jupiter.api.Assertions.assertEquals(1, providerCalls.get());
        assertThatElapsedLessThan(started, Duration.ofMillis(800));
    }

    @Test
    void loopbackHttpNeverFollowsRedirectsAndEnforcesOneTotalChunkedReadDeadline() throws Exception {
        AtomicInteger redirectedCalls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Location", "/elsewhere");
            exchange.sendResponseHeaders(302, 0);
            exchange.close();
        });
        server.createContext("/elsewhere", exchange -> {
            redirectedCalls.incrementAndGet(); exchange.sendResponseHeaders(404, -1); exchange.close();
        });
        server.start();
        var gateway = gateway(Duration.ofMillis(300));
        assertThrows(ApiException.class, () -> gateway.complete("{}", new AssistantChatRequest("Question", AssistantLocale.en, null)));
        org.junit.jupiter.api.Assertions.assertEquals(0, redirectedCalls.get());

        server.stop(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, 0); // Chunked body without Content-Length.
            exchange.getResponseBody().write("{\"choices\":[".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            try { Thread.sleep(1000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            try { exchange.getResponseBody().write("{}]}".getBytes(StandardCharsets.UTF_8)); } catch (java.io.IOException ignored) { }
            exchange.close();
        });
        server.start();
        long started = System.nanoTime();
        ApiException bodyTimeout = assertThrows(ApiException.class, () -> gateway(Duration.ofMillis(250)).complete("{}",
            new AssistantChatRequest("Question", AssistantLocale.en, null)));
        org.junit.jupiter.api.Assertions.assertEquals(504, bodyTimeout.status().value());
        assertThatElapsedLessThan(started, Duration.ofMillis(800));
    }

    @Test
    void mapsStalledProviderHeadersToGatewayTimeout() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            exchange.getRequestBody().readAllBytes();
            try { Thread.sleep(1000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            try { exchange.sendResponseHeaders(200, -1); } catch (java.io.IOException ignored) { }
            exchange.close();
        });
        server.start();
        ApiException headerTimeout = assertThrows(ApiException.class, () -> gateway(Duration.ofMillis(250)).complete("{}",
            new AssistantChatRequest("Question", AssistantLocale.en, null)));
        org.junit.jupiter.api.Assertions.assertEquals(504, headerTimeout.status().value());
    }

    private InceptionAssistantGateway gateway(Duration timeout) {
        AssistantProperties properties = new AssistantProperties(); properties.setEnabled(true); properties.setApiKey("test-only");
        properties.setEndpoint(java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat"));
        properties.setAllowLoopbackHttp(true);
        return new InceptionAssistantGateway(properties, new ObjectMapper(), timeout);
    }

    private static void assertThatElapsedLessThan(long started, Duration limit) {
        org.junit.jupiter.api.Assertions.assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(limit) < 0);
    }
}
