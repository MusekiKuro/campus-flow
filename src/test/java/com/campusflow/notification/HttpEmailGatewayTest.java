package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class HttpEmailGatewayTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(3);

    private FakeMailFixture fixture;

    @BeforeEach
    void startFixture() throws Exception {
        fixture = new FakeMailFixture();
    }

    @AfterEach
    void stopFixture() throws Exception {
        if (fixture != null) fixture.close();
    }

    @Test
    void readsTheExactIdempotencyWindowAndValidatesAConfirmedReceipt() throws Exception {
        HttpEmailGateway gateway = new HttpEmailGateway(fixture.uri());
        String key = "cf12:event:confirmed:recipient:EMAIL";
        EmailMessage email = email("ru", "subject-1");

        assertThat(gateway.idempotencyWindow()).isEqualTo(Duration.ofMinutes(30));
        assertThat(gateway.send(email, key)).isEqualTo(EmailSendResult.CONFIRMED);
        assertThat(gateway.send(email, key)).isEqualTo(EmailSendResult.CONFIRMED);

        JsonNode messages = fixture.json("/__fixture/inbox").path("messages");
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).path("idempotencyKey").asText()).isEqualTo(key);
        assertThat(messages.get(0).path("messageId").asText()).isNotBlank();
        assertThat(Instant.parse(messages.get(0).path("acceptedAt").asText())).isNotNull();
        assertThat(messages.get(0).path("email").path("to").asText()).isEqualTo(email.recipientAddress());
        assertThat(messages.get(0).path("email").path("locale").asText()).isEqualTo("ru");
    }

    @Test
    void acceptedButLostResponseIsUnknownAndOneExplicitSameKeyCallDeduplicates() throws Exception {
        fixture.setNextMode("accepted-but-lost");
        try (CountingProxy proxy = new CountingProxy(fixture.port())) {
            HttpEmailGateway gateway = new HttpEmailGateway(proxy.uri());
            String key = "cf12:event:lost:recipient:EMAIL";
            EmailMessage email = email("kk", "subject-lost");

            assertThat(gateway.send(email, key)).isEqualTo(EmailSendResult.UNKNOWN);
            assertThat(proxy.emailRequestCount()).isEqualTo(1);
            assertThat(fixture.json("/__fixture/inbox").path("messages")).hasSize(1);

            // A retry is an explicit second call; the adapter must not issue it automatically.
            assertThat(gateway.send(email, key)).isEqualTo(EmailSendResult.CONFIRMED);
            assertThat(proxy.emailRequestCount()).isEqualTo(2);
            assertThat(fixture.json("/__fixture/inbox").path("messages")).hasSize(1);
        }
    }

    @Test
    void mapsFixtureRetryableAndPermanentFailuresWithoutClaimingAcceptance() throws Exception {
        HttpEmailGateway gateway = new HttpEmailGateway(fixture.uri());
        fixture.setNextMode("retryable");
        assertThat(gateway.send(email("en", "subject-retry"), "cf12:event:retry:recipient:EMAIL"))
            .isEqualTo(EmailSendResult.RETRYABLE);

        fixture.setNextMode("permanent");
        assertThat(gateway.send(email("en", "subject-permanent"), "cf12:event:permanent:recipient:EMAIL"))
            .isEqualTo(EmailSendResult.PERMANENT_FAILURE);
        assertThat(fixture.json("/__fixture/inbox").path("messages")).isEmpty();
    }

    @Test
    void mapsConflictingIdempotencyPayloadToUnknown() throws Exception {
        HttpEmailGateway gateway = new HttpEmailGateway(fixture.uri());
        String key = "cf12:event:conflict:recipient:EMAIL";
        assertThat(gateway.send(email("en", "subject-original"), key)).isEqualTo(EmailSendResult.CONFIRMED);

        assertThat(gateway.send(email("en", "subject-changed"), key)).isEqualTo(EmailSendResult.UNKNOWN);
        assertThat(fixture.json("/__fixture/inbox").path("messages")).hasSize(1);
    }

    @Test
    void mapsUnauthorizedForbiddenAndUnprocessableResponsesToPermanentFailure() throws Exception {
        try (StubGateway stub = new StubGateway()) {
            HttpEmailGateway gateway = new HttpEmailGateway(stub.uri());
            for (int status : new int[] { 401, 403, 422 }) {
                stub.emailResponse(status, "{\"outcome\":\"PERMANENT_FAILURE\",\"httpStatus\":" + status + "}");
                assertThat(gateway.send(email("en", "subject-status"), "cf12:event:status:" + status + ":EMAIL"))
                    .as("HTTP %s is a permanent failure", status)
                    .isEqualTo(EmailSendResult.PERMANENT_FAILURE);
            }
        }
    }

    @Test
    void malformedSuccessAndRedirectRemainUnknownWithoutFollowingRedirect() throws Exception {
        try (StubGateway stub = new StubGateway()) {
            HttpEmailGateway gateway = new HttpEmailGateway(stub.uri());
            stub.emailResponse(202, "{\"outcome\":\"CONFIRMED\",\"httpStatus\":202}");
            assertThat(gateway.send(email("en", "subject-malformed"), "cf12:event:malformed:EMAIL"))
                .isEqualTo(EmailSendResult.UNKNOWN);

            stub.redirectEmail("http://example.invalid/should-not-be-contacted");
            assertThat(gateway.send(email("en", "subject-redirect"), "cf12:event:redirect:EMAIL"))
                .isEqualTo(EmailSendResult.UNKNOWN);
            assertThat(stub.emailRequestCount()).isEqualTo(2);
        }
    }

    @Test
    void refusesNonLoopbackGatewayUris() {
        assertThatThrownBy(() -> new HttpEmailGateway(URI.create("http://example.invalid:8787")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private static EmailMessage email(String locale, String subject) {
        return new EmailMessage("student@example.invalid", locale, subject, "Generic notification", "<p>Generic notification</p>");
    }

    private static final class FakeMailFixture implements AutoCloseable {

        private final int port = freePort();
        private final Process process;
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(300)).build();

        FakeMailFixture() throws Exception {
            ProcessBuilder builder = new ProcessBuilder("node", "scripts/notification-mail-fixture/server.mjs")
                .directory(Path.of(System.getProperty("user.dir")).toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.environment().put("MAIL_FIXTURE_PORT", Integer.toString(port));
            process = builder.start();
            awaitReady();
        }

        int port() {
            return port;
        }

        URI uri() {
            return URI.create("http://127.0.0.1:" + port);
        }

        JsonNode json(String path) throws Exception {
            HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri().resolve(path)).timeout(TEST_TIMEOUT).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(response.statusCode()).isEqualTo(200);
            return JSON.readTree(response.body());
        }

        void setNextMode(String mode) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(uri().resolve("/__fixture/next-mode"))
                .timeout(TEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("mode", mode))))
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(response.statusCode()).isEqualTo(200);
        }

        private void awaitReady() throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) throw new IllegalStateException("Local fake mail fixture exited during startup");
                try {
                    if ("ready".equals(json("/__fixture/status").path("status").asText())) return;
                } catch (IOException | InterruptedException ignored) {
                    Thread.sleep(50);
                }
            }
            throw new IllegalStateException("Local fake mail fixture did not become ready");
        }

        @Override
        public void close() throws Exception {
            process.destroy();
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly();
        }
    }

    private static final class CountingProxy implements AutoCloseable {

        private final AtomicInteger emailRequestCount = new AtomicInteger();
        private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(new java.net.ProxySelector() {
                @Override
                public java.util.List<java.net.Proxy> select(URI uri) {
                    return java.util.List.of(java.net.Proxy.NO_PROXY);
                }

                @Override
                public void connectFailed(URI uri, java.net.SocketAddress address, IOException error) {}
            })
            .build();
        private final HttpServer server;
        private final int fixturePort;

        CountingProxy(int fixturePort) throws IOException {
            this.fixturePort = fixturePort;
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            server.createContext("/", this::forward);
            server.start();
        }

        URI uri() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        }

        int emailRequestCount() {
            return emailRequestCount.get();
        }

        private void forward(HttpExchange exchange) throws IOException {
            try (exchange) {
                if (!"POST".equals(exchange.getRequestMethod()) || !"/v1/emails".equals(exchange.getRequestURI().getPath())) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                emailRequestCount.incrementAndGet();
                HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + fixturePort + "/v1/emails"))
                    .timeout(TEST_TIMEOUT)
                    .header("Content-Type", exchange.getRequestHeaders().getFirst("Content-Type"))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(exchange.getRequestBody().readAllBytes()));
                String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
                if (key != null) request.header("Idempotency-Key", key);
                try {
                    HttpResponse<byte[]> response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
                    byte[] body = response.body();
                    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                    exchange.sendResponseHeaders(response.statusCode(), body.length);
                    exchange.getResponseBody().write(body);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    exchange.close();
                } catch (IOException lostResponse) {
                    exchange.close();
                }
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static final class StubGateway implements AutoCloseable {

        private final AtomicInteger emailRequestCount = new AtomicInteger();
        private final HttpServer server;
        private volatile int emailStatus = 202;
        private volatile String emailBody = "{}";
        private volatile String redirectLocation;

        StubGateway() throws IOException {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            server.createContext("/__fixture/status", exchange -> respond(exchange, 200,
                "{\"status\":\"ready\",\"idempotencyWindowMs\":1800000,\"outboundDelivery\":false,\"persistence\":\"memory-only\"}"));
            server.createContext("/v1/emails", exchange -> {
                emailRequestCount.incrementAndGet();
                String redirect = redirectLocation;
                if (redirect != null) {
                    exchange.getResponseHeaders().set("Location", redirect);
                    respond(exchange, 302, "");
                } else {
                    respond(exchange, emailStatus, emailBody);
                }
            });
            server.start();
        }

        URI uri() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        }

        int emailRequestCount() {
            return emailRequestCount.get();
        }

        void emailResponse(int status, String body) {
            redirectLocation = null;
            emailStatus = status;
            emailBody = body;
        }

        void redirectEmail(String location) {
            redirectLocation = location;
        }

        private static void respond(HttpExchange exchange, int status, String body) throws IOException {
            try (exchange) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }
}
