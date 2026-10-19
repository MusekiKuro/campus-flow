package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.campusflow.shared.ApiException;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class OpenRouterAssistantGatewayTest {
    private static final String VALID = """
        {"choices":[{"finish_reason":"stop","message":{"content":"{\\"answer\\":\\"Current status\\",\\"sourceIds\\":[]}"}}]}
        """;
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test
    void sendsProviderRequiredSchemaAndOnlyOpenRouterBearer() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        start(exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, VALID);
        });

        AssistantGateway.Result result = gateway(Duration.ofSeconds(2)).complete("project facts",
            new AssistantChatRequest(" Status? ", AssistantLocale.en, java.util.List.of(new AssistantMessageDTO("assistant", "Earlier"))));

        assertEquals("Current status", result.answer());
        assertEquals("Bearer openrouter-test-key", authorization.get());
        JsonNode sent = mapper.readTree(body.get());
        assertEquals("openrouter/free", sent.path("model").asString());
        assertEquals(2048, sent.path("max_tokens").asInt());
        assertEquals(0.5, sent.path("temperature").asDouble());
        assertFalse(sent.path("stream").asBoolean());
        assertTrue(sent.path("provider").path("require_parameters").asBoolean());
        assertEquals("json_schema", sent.path("response_format").path("type").asString());
        assertTrue(sent.path("response_format").path("json_schema").path("strict").asBoolean());
        assertFalse(sent.has("reasoning_effort"));
        assertFalse(sent.has("max_completion_tokens"));
        assertEquals("Earlier", sent.path("messages").get(2).path("content").asString());
        assertEquals("Status?", sent.path("messages").get(3).path("content").asString());
    }

    @Test
    void rejectsHttp200ErrorAndUnsafeFinishWithoutReturningProviderText() throws Exception {
        AtomicReference<String> payload = new AtomicReference<>("{\"error\":{\"message\":\"private upstream detail\"}}");
        start(exchange -> respond(exchange, 200, payload.get()));
        assertProviderError(() -> gateway(Duration.ofSeconds(2)).complete("{}", request()));
        payload.set("{\"choices\":[{\"finish_reason\":\"error\",\"message\":{\"content\":\"{}\"}}]}");
        assertProviderError(() -> gateway(Duration.ofSeconds(2)).complete("{}", request()));
    }

    @Test
    void rateLimitReturnsImmediatelyWithoutReadingSlowErrorBody() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        start(exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(429, 0);
            exchange.getResponseBody().write("private upstream detail".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            try { Thread.sleep(1000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        long started = System.nanoTime();
        ApiException failure = assertThrows(ApiException.class, () -> gateway(Duration.ofMillis(300)).complete("{}", request()));
        assertEquals(429, failure.status().value());
        assertEquals("assistant.rateLimited", failure.code());
        assertEquals(1, requests.get());
        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofMillis(850)) < 0);
    }

    @Test
    void neverFollowsRedirectAndRejectsMalformedOrOversizedChunkedBody() throws Exception {
        AtomicInteger redirected = new AtomicInteger();
        AtomicReference<String> payload = new AtomicReference<>(null);
        start(exchange -> {
            if (payload.get() == null) {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().add("Location", "/elsewhere");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            } else {
                respond(exchange, 200, payload.get());
            }
        });
        server.createContext("/elsewhere", exchange -> {
            redirected.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close();
        });
        assertProviderError(() -> gateway(Duration.ofSeconds(2)).complete("{}", request()));
        assertEquals(0, redirected.get());
        payload.set("{not-json");
        assertProviderError(() -> gateway(Duration.ofSeconds(2)).complete("{}", request()));
        payload.set("x".repeat(65 * 1024));
        assertProviderError(() -> gateway(Duration.ofSeconds(2)).complete("{}", request()));
    }

    @Test
    void oneDeadlineBoundsStalledHeadersAndChunkedBody() throws Exception {
        AtomicInteger phase = new AtomicInteger();
        start(exchange -> {
            exchange.getRequestBody().readAllBytes();
            if (phase.getAndIncrement() == 0) {
                try { Thread.sleep(1000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                try { exchange.sendResponseHeaders(200, -1); } catch (IOException ignored) { }
            } else {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write("{\"choices\":[".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                try { Thread.sleep(1000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
            exchange.close();
        });
        ApiException header = assertThrows(ApiException.class, () -> gateway(Duration.ofMillis(250)).complete("{}", request()));
        ApiException body = assertThrows(ApiException.class, () -> gateway(Duration.ofMillis(250)).complete("{}", request()));
        assertEquals(504, header.status().value());
        assertEquals(504, body.status().value());
    }

    @Test
    void rejectsUnapprovedEndpointsBeforeSending() {
        AssistantProperties properties = properties();
        properties.setOpenrouterEndpoint(URI.create("https://openrouter.ai:8443/api/v1/chat/completions"));
        assertProviderError(() -> new OpenRouterAssistantGateway(properties, mapper).complete("{}", request()));
        properties.setOpenrouterEndpoint(URI.create("https://other.example/api/v1/chat/completions"));
        assertProviderError(() -> new OpenRouterAssistantGateway(properties, mapper).complete("{}", request()));
    }

    private void start(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", handler);
        server.setExecutor(command -> {
            Thread worker = new Thread(command, "openrouter-loopback-test");
            worker.setDaemon(true);
            worker.start();
        });
        server.start();
    }

    private OpenRouterAssistantGateway gateway(Duration timeout) {
        AssistantProperties properties = properties();
        properties.setAllowLoopbackHttp(true);
        properties.setOpenrouterEndpoint(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat"));
        return new OpenRouterAssistantGateway(properties, mapper, timeout);
    }

    private static AssistantProperties properties() {
        AssistantProperties properties = new AssistantProperties();
        properties.setEnabled(true);
        properties.setApiKey("inception-secret-must-not-appear");
        properties.setOpenrouterApiKey("openrouter-test-key");
        return properties;
    }

    private static AssistantChatRequest request() { return new AssistantChatRequest("Question", AssistantLocale.en, null); }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        exchange.getRequestBody().readAllBytes();
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, 0);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void assertProviderError(org.junit.jupiter.api.function.Executable call) {
        ApiException failure = assertThrows(ApiException.class, call);
        assertEquals(502, failure.status().value());
        assertEquals("assistant.providerError", failure.code());
        assertFalse(failure.getMessage().contains("private upstream detail"));
    }
}
