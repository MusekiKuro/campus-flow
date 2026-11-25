package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Import(NotificationEmailGatewayIT.GatewayTestConfiguration.class)
@TestPropertySource(properties = { "campusflow.notifications.email.enabled=true", "campusflow.notifications.poll-interval-ms=2147483647" })
class NotificationEmailGatewayIT extends NotificationTestSupport {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static GatewayHarness gatewayHarness;

    @Autowired
    NotificationEventProcessor eventProcessor;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ObservedHttpEmailGateway observedGateway;

    @Autowired
    AutowireCapableBeanFactory beanFactory;

    private List<SuspendedDelivery> suspendedDeliveries = List.of();

    @DynamicPropertySource
    static void registerGatewayUri(DynamicPropertyRegistry registry) {
        registry.add("campusflow.notifications.email.gateway-uri", () -> harness().proxy.uri().toString());
    }

    @BeforeEach
    void prepareGatewayAndQueue() throws Exception {
        harness().fixture.reset();
        harness().proxy.reset();
        observedGateway.reset();
        tx.executeWithoutResult(status -> {
            suspendedDeliveries = jdbcTemplate.query(
                "select id,next_attempt_at from cf_notification_delivery where channel='EMAIL' " +
                    "and status in ('PENDING','RETRYABLE','UNKNOWN') and next_attempt_at is not null order by id",
                (rs, row) -> new SuspendedDelivery(rs.getLong("id"), rs.getTimestamp("next_attempt_at"))
            );
            for (SuspendedDelivery delivery : suspendedDeliveries) {
                jdbcTemplate.update("update cf_notification_delivery set next_attempt_at=null where id=?", delivery.id());
            }
            Integer dueDeliveries = jdbcTemplate.queryForObject(
                "select count(*) from cf_notification_delivery where channel='EMAIL' " +
                    "and status in ('PENDING','RETRYABLE','UNKNOWN') and next_attempt_at<=now()",
                Integer.class
            );
            assertThat(dueDeliveries).as("preexisting email work is suspended before the fixture creates its row").isZero();
        });
    }

    @AfterEach
    void restoreQueueAndResetFixture() throws Exception {
        try {
            tx.executeWithoutResult(status -> {
                for (SuspendedDelivery delivery : suspendedDeliveries) {
                    jdbcTemplate.update(
                        "update cf_notification_delivery set next_attempt_at=? " + "where id=? and next_attempt_at is null",
                        delivery.nextAttemptAt(),
                        delivery.id()
                    );
                }
            });
        } finally {
            suspendedDeliveries = List.of();
            try {
                harness().fixture.reset();
            } finally {
                harness().proxy.reset();
                observedGateway.reset();
            }
        }
    }

    @AfterAll
    static void stopGatewayProcesses() throws Exception {
        if (gatewayHarness != null) {
            gatewayHarness.close();
            gatewayHarness = null;
        }
    }

    @Test
    void acceptedButLostDeliveryIsRecoveredByFreshWorkerWithSameKeyAndOneFixtureMessage() throws Exception {
        Fixture fixture = fixture("IN_PROGRESS");
        feedback(fixture, "Generic feedback notice");
        String originalAddress = configureOnlyMember(fixture, "kk");
        harness().fixture.setNextMode("accepted-but-lost");
        long notificationId = processNewestEvent(fixture, "NEW_FEEDBACK");
        Map<String, Object> first = emailDelivery(notificationId);
        String key = (String) first.get("delivery_key");
        assertThat(key).isNotBlank();

        NotificationEmailDeliveryWorker firstWorker = newWorker();
        assertThat(dispatchFromCallerTransaction(firstWorker)).isEqualTo(1);

        Map<String, Object> unknown = emailDelivery(notificationId);
        assertThat(unknown.get("status")).isEqualTo("UNKNOWN");
        assertThat(unknown.get("attempt_count")).isEqualTo(1);
        assertThat(unknown.get("first_attempt_at")).isNotNull();
        assertThat(unknown.get("idempotency_expires_at")).isNotNull();
        assertThat(deliveryStatus(notificationId, "IN_APP")).isEqualTo("CONFIRMED");
        assertThat(harness().fixture.inbox()).hasSize(1);
        assertThat(harness().proxy.postsFor(key)).hasSize(1);
        assertThat(observedGateway.callsFor(key))
            .singleElement()
            .satisfies(call -> assertThat(call.transactionActive()).isFalse());

        JsonNode originalEnvelope = json.readTree((String) first.get("email_message_json"));
        String changedAddress = "changed-" + UUID.randomUUID() + "@example.invalid";
        tx.executeWithoutResult(status ->
            jdbcTemplate.update("update jhi_user set email=?,lang_key='en' where id=?", changedAddress, fixture.member().id())
        );
        tx.executeWithoutResult(status ->
            jdbcTemplate.update("update cf_notification_delivery set next_attempt_at=now() where id=?", first.get("id"))
        );

        NotificationEmailDeliveryWorker restartedWorkerInstance = newWorker();
        assertThat(restartedWorkerInstance).isNotSameAs(firstWorker);
        assertThat(dispatchFromCallerTransaction(restartedWorkerInstance)).isEqualTo(1);

        Map<String, Object> confirmed = emailDelivery(notificationId);
        assertThat(confirmed.get("status")).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("attempt_count")).isEqualTo(2);
        assertThat(confirmed.get("delivery_key")).isEqualTo(key);
        assertThat(confirmed.get("locale")).isEqualTo("kk");
        assertThat(confirmed.get("first_attempt_at")).isEqualTo(unknown.get("first_attempt_at"));
        assertThat(confirmed.get("idempotency_expires_at")).isEqualTo(unknown.get("idempotency_expires_at"));
        JsonNode confirmedEnvelope = json.readTree((String) confirmed.get("email_message_json"));
        assertThat(confirmedEnvelope.path("_deliveryGateway").asText()).isEqualTo("local-fake-v1");
        var messageWithoutBinding = ((tools.jackson.databind.node.ObjectNode) confirmedEnvelope).deepCopy();
        messageWithoutBinding.remove("_deliveryGateway");
        assertThat(messageWithoutBinding).isEqualTo(originalEnvelope);
        assertThat(confirmed.get("next_attempt_at")).isNull();
        assertThat(harness().proxy.postsFor(key)).hasSize(2);
        assertThat(harness().proxy.postsFor(key).get(0).statusCode()).isNull();
        assertThat(harness().proxy.postsFor(key).get(1).statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(harness().proxy.postsFor(key).get(0).requestBody())).isEqualTo(originalEnvelope);
        assertThat(JSON.readTree(harness().proxy.postsFor(key).get(1).requestBody())).isEqualTo(originalEnvelope);
        assertThat(JSON.readTree(harness().proxy.postsFor(key).get(1).responseBody()).path("deduplicated").asBoolean()).isTrue();
        JsonNode inboxEntry = harness().fixture.inbox().get(0);
        assertThat(inboxEntry.path("idempotencyKey").asText()).isEqualTo(key);
        assertThat(inboxEntry.path("email").path("to").asText()).isEqualTo(originalAddress);
        assertThat(inboxEntry.path("email").path("locale").asText()).isEqualTo("kk");
        assertThat(harness().fixture.inbox()).hasSize(1);
        List<ObservedSend> observedCalls = observedGateway.callsFor(key);
        assertThat(observedCalls)
            .hasSize(2)
            .allSatisfy(call -> assertThat(call.transactionActive()).isFalse());
        assertThat(observedCalls.get(1).message()).isEqualTo(observedCalls.get(0).message());
        assertThat(deliveryStatus(notificationId, "IN_APP")).isEqualTo("CONFIRMED");
    }

    @Test
    void freshWorkerRechecksCurrentAccessBeforeRetryingAnUnknownDelivery() throws Exception {
        Fixture fixture = fixture("IN_PROGRESS");
        feedback(fixture, "Generic feedback notice");
        configureOnlyMember(fixture, "ru");
        harness().fixture.setNextMode("accepted-but-lost");
        long notificationId = processNewestEvent(fixture, "NEW_FEEDBACK");
        String key = (String) emailDelivery(notificationId).get("delivery_key");

        assertThat(dispatchFromCallerTransaction(newWorker())).isEqualTo(1);
        assertThat(emailDelivery(notificationId).get("status")).isEqualTo("UNKNOWN");
        tx.executeWithoutResult(status -> {
            jdbcTemplate.update(
                "update cf_project_member set left_at=now(),left_by_user_id=?,version=version+1 " +
                    "where project_id=? and user_id=? and left_at is null",
                fixture.leader().id(),
                fixture.projectId(),
                fixture.member().id()
            );
            jdbcTemplate.update(
                "update cf_notification_delivery set next_attempt_at=now() where notification_id=? " + "and channel='EMAIL'",
                notificationId
            );
        });

        assertThat(dispatchFromCallerTransaction(newWorker())).isZero();

        Map<String, Object> suppressed = emailDelivery(notificationId);
        assertThat(suppressed.get("status")).isEqualTo("UNKNOWN");
        assertThat(suppressed.get("next_attempt_at")).isNull();
        assertThat(suppressed.get("last_error")).isEqualTo("RECIPIENT_NO_LONGER_ELIGIBLE");
        assertThat(harness().proxy.postsFor(key)).hasSize(1);
        assertThat(harness().fixture.inbox()).hasSize(1);
        assertThat(deliveryStatus(notificationId, "IN_APP")).isEqualTo("CONFIRMED");
    }

    @Test
    void actualFixture503DoesNotUndoCommittedEvaluationOrConfirmedInAppDelivery() throws Exception {
        Fixture fixture = fixture("REVIEW");
        accept(fixture, 89);
        String address = configureOnlyMember(fixture, "en");
        harness().fixture.setNextMode("retryable");
        long notificationId = processNewestEvent(fixture, "EVALUATION_RECEIVED");
        long evaluationId = jdbcTemplate.queryForObject("select id from cf_evaluation where project_id=?", Long.class, fixture.projectId());
        String key = (String) emailDelivery(notificationId).get("delivery_key");

        assertThat(dispatchFromCallerTransaction(newWorker())).isEqualTo(1);

        assertThat(jdbcTemplate.queryForObject("select status from cf_project where id=?", String.class, fixture.projectId())).isEqualTo(
            "COMPLETED"
        );
        assertThat(jdbcTemplate.queryForObject("select total_score from cf_evaluation where id=?", Integer.class, evaluationId)).isEqualTo(
            89
        );
        assertThat(
            jdbcTemplate.queryForObject("select count(*) from cf_evaluation where project_id=?", Integer.class, fixture.projectId())
        ).isEqualTo(1);
        assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from cf_project_history where project_id=? " + "and event_type='COMPLETED'",
                Integer.class,
                fixture.projectId()
            )
        ).isEqualTo(1);
        assertThat(
            jdbcTemplate.queryForObject(
                "select published_at is not null from cf_outbox_event " + "where event_type='EVALUATION_RECEIVED' and project_id=?",
                Boolean.class,
                fixture.projectId()
            )
        ).isTrue();
        assertThat(deliveryStatus(notificationId, "IN_APP")).isEqualTo("CONFIRMED");
        assertThat(emailDelivery(notificationId).get("status")).isEqualTo("RETRYABLE");
        assertThat(emailDelivery(notificationId).get("attempt_count")).isEqualTo(1);
        assertThat(harness().proxy.postsFor(key)).hasSize(1);
        assertThat(harness().proxy.postsFor(key).get(0).statusCode()).isEqualTo(503);
        assertThat(JSON.readTree(harness().proxy.postsFor(key).get(0).responseBody()).path("outcome").asText()).isEqualTo("RETRYABLE");
        assertThat(JSON.readTree(harness().proxy.postsFor(key).get(0).requestBody()).path("to").asText()).isEqualTo(address);
        assertThat(harness().fixture.inbox()).isEmpty();
        assertThat(observedGateway.callsFor(key))
            .singleElement()
            .satisfies(call -> assertThat(call.transactionActive()).isFalse());
    }

    private String configureOnlyMember(Fixture fixture, String locale) {
        String address = "member-" + UUID.randomUUID() + "@example.invalid";
        tx.executeWithoutResult(status -> {
            jdbcTemplate.update(
                "update jhi_user set activated=false where id in (?,?,?,?,?,?)",
                fixture.leader().id(),
                fixture.unselected().id(),
                fixture.outsider().id(),
                fixture.mentor().id(),
                fixture.replacement().id(),
                fixture.admin().id()
            );
            jdbcTemplate.update("update jhi_user set email=?,lang_key=? where id=?", address, locale, fixture.member().id());
        });
        return address;
    }

    private long processNewestEvent(Fixture fixture, String eventType) {
        Long outboxId = jdbcTemplate.queryForObject(
            "select id from cf_outbox_event where project_id=? " + "and event_type=? order by id desc limit 1",
            Long.class,
            fixture.projectId(),
            eventType
        );
        assertThat(outboxId).isNotNull();
        assertThat(eventProcessor.processOne(outboxId)).isTrue();
        return jdbcTemplate.queryForObject(
            "select id from cf_notification where project_id=? and recipient_id=? " + "and template_key=? order by id desc limit 1",
            Long.class,
            fixture.projectId(),
            fixture.member().id(),
            eventType
        );
    }

    private NotificationEmailDeliveryWorker newWorker() {
        return beanFactory.createBean(NotificationEmailDeliveryWorker.class);
    }

    private int dispatchFromCallerTransaction(NotificationEmailDeliveryWorker worker) {
        return tx.execute(status -> worker.dispatchDueBatch());
    }

    private Map<String, Object> emailDelivery(long notificationId) {
        return jdbcTemplate.queryForMap(
            "select id,status,locale,delivery_key,attempt_count,next_attempt_at,last_error," +
                "first_attempt_at::text as first_attempt_at,idempotency_expires_at::text as idempotency_expires_at," +
                "email_message_json::text as email_message_json from cf_notification_delivery " +
                "where notification_id=? and channel='EMAIL'",
            notificationId
        );
    }

    private String deliveryStatus(long notificationId, String channel) {
        return jdbcTemplate.queryForObject(
            "select status from cf_notification_delivery " + "where notification_id=? and channel=?",
            String.class,
            notificationId,
            channel
        );
    }

    private static synchronized GatewayHarness harness() {
        if (gatewayHarness == null) {
            try {
                gatewayHarness = new GatewayHarness();
            } catch (Exception failure) {
                throw new IllegalStateException("Could not start the loopback fake-mail fixture", failure);
            }
        }
        return gatewayHarness;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class GatewayTestConfiguration {

        @Bean
        @Primary
        ObservedHttpEmailGateway observedHttpEmailGateway(HttpEmailGateway gateway) {
            return new ObservedHttpEmailGateway(gateway);
        }
    }

    static final class ObservedHttpEmailGateway implements EmailGateway {

        private final HttpEmailGateway delegate;
        private final List<ObservedSend> sends = new CopyOnWriteArrayList<>();

        ObservedHttpEmailGateway(HttpEmailGateway delegate) {
            this.delegate = delegate;
        }

        @Override
        public EmailSendResult send(EmailMessage message, String idempotencyKey) {
            sends.add(new ObservedSend(message, idempotencyKey, TransactionSynchronizationManager.isActualTransactionActive()));
            return delegate.send(message, idempotencyKey);
        }

        @Override
        public Duration idempotencyWindow() {
            return delegate.idempotencyWindow();
        }

        @Override
        public Duration requestTimeout() {
            return delegate.requestTimeout();
        }

        List<ObservedSend> callsFor(String key) {
            return sends
                .stream()
                .filter(call -> key.equals(call.idempotencyKey()))
                .toList();
        }

        void reset() {
            sends.clear();
        }
    }

    private record ObservedSend(EmailMessage message, String idempotencyKey, boolean transactionActive) {}

    private record SuspendedDelivery(long id, Timestamp nextAttemptAt) {}

    private static final class GatewayHarness implements AutoCloseable {

        private final LocalMailFixture fixture;
        private final CountingProxy proxy;

        GatewayHarness() throws Exception {
            LocalMailFixture runningFixture = new LocalMailFixture();
            fixture = runningFixture;
            try {
                proxy = new CountingProxy(runningFixture.uri());
            } catch (IOException failure) {
                runningFixture.close();
                throw failure;
            }
        }

        @Override
        public void close() throws Exception {
            proxy.close();
            fixture.close();
        }
    }

    private static final class LocalMailFixture implements AutoCloseable {

        private final int port = freePort();
        private final Process process;
        private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(500))
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(directProxySelector())
            .build();

        LocalMailFixture() throws Exception {
            ProcessBuilder builder = new ProcessBuilder("node", "scripts/notification-mail-fixture/server.mjs")
                .directory(Path.of(System.getProperty("user.dir")).toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.environment().put("MAIL_FIXTURE_PORT", Integer.toString(port));
            process = builder.start();
            try {
                awaitReady();
            } catch (Exception failure) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                throw failure;
            }
        }

        URI uri() {
            return URI.create("http://127.0.0.1:" + port);
        }

        JsonNode inbox() throws Exception {
            return json("/__fixture/inbox").path("messages");
        }

        void setNextMode(String mode) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(uri().resolve("/__fixture/next-mode"))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("mode", mode))))
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(response.statusCode()).isEqualTo(200);
        }

        void reset() throws Exception {
            HttpRequest request = HttpRequest.newBuilder(uri().resolve("/__fixture/reset"))
                .timeout(REQUEST_TIMEOUT)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(response.statusCode()).isEqualTo(200);
        }

        private JsonNode json(String path) throws Exception {
            HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri().resolve(path)).timeout(REQUEST_TIMEOUT).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            assertThat(response.statusCode()).isEqualTo(200);
            return JSON.readTree(response.body());
        }

        private void awaitReady() throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) throw new IllegalStateException("Local fake-mail fixture exited during startup");
                try {
                    JsonNode status = json("/__fixture/status");
                    if (
                        "ready".equals(status.path("status").asText()) &&
                        !status.path("outboundDelivery").asBoolean(true) &&
                        "memory-only".equals(status.path("persistence").asText())
                    ) return;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                } catch (IOException unavailable) {
                    Thread.sleep(50);
                }
            }
            throw new IllegalStateException("Local fake-mail fixture did not become ready");
        }

        @Override
        public void close() throws Exception {
            process.destroy();
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        }
    }

    private static final class CountingProxy implements AutoCloseable {

        private final URI fixtureUri;
        private final List<CapturedPost> posts = new CopyOnWriteArrayList<>();
        private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(1))
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(directProxySelector())
            .build();
        private final HttpServer server;

        CountingProxy(URI fixtureUri) throws IOException {
            this.fixtureUri = fixtureUri;
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            server.createContext("/", this::forward);
            server.start();
        }

        URI uri() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        }

        List<CapturedPost> postsFor(String key) {
            return posts
                .stream()
                .filter(post -> key.equals(post.idempotencyKey()))
                .toList();
        }

        void reset() {
            posts.clear();
        }

        private void forward(HttpExchange exchange) throws IOException {
            CapturedPost captured = null;
            try (exchange) {
                byte[] requestBody = exchange.getRequestBody().readAllBytes();
                String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
                boolean emailPost = "POST".equals(exchange.getRequestMethod()) && "/v1/emails".equals(exchange.getRequestURI().getPath());
                if (emailPost) {
                    captured = new CapturedPost(key, new String(requestBody, StandardCharsets.UTF_8));
                    posts.add(captured);
                }

                URI incoming = URI.create(exchange.getRequestURI().toString());
                if (incoming.isAbsolute() || incoming.getRawAuthority() != null) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                URI target = fixtureUri.resolve(incoming);
                if (!"127.0.0.1".equals(target.getHost()) || target.getPort() != fixtureUri.getPort()) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                HttpRequest.Builder request = HttpRequest.newBuilder(target).timeout(REQUEST_TIMEOUT);
                String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                if (contentType != null) request.header("Content-Type", contentType);
                String accept = exchange.getRequestHeaders().getFirst("Accept");
                if (accept != null) request.header("Accept", accept);
                if (key != null) request.header("Idempotency-Key", key);
                if ("GET".equals(exchange.getRequestMethod())) {
                    request.GET();
                } else if ("POST".equals(exchange.getRequestMethod())) {
                    request.POST(HttpRequest.BodyPublishers.ofByteArray(requestBody));
                } else {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }

                HttpResponse<byte[]> response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
                byte[] responseBody = response.body();
                if (captured != null) {
                    captured.complete(response.statusCode(), new String(responseBody, StandardCharsets.UTF_8));
                }
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(response.statusCode(), responseBody.length);
                exchange.getResponseBody().write(responseBody);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                if (captured != null) captured.complete(null, null);
                exchange.close();
            } catch (IOException lostResponse) {
                if (captured != null) captured.complete(null, null);
                exchange.close();
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static final class CapturedPost {

        private final String idempotencyKey;
        private final String requestBody;
        private volatile Integer statusCode;
        private volatile String responseBody;

        CapturedPost(String idempotencyKey, String requestBody) {
            this.idempotencyKey = idempotencyKey;
            this.requestBody = requestBody;
        }

        String idempotencyKey() {
            return idempotencyKey;
        }

        String requestBody() {
            return requestBody;
        }

        Integer statusCode() {
            return statusCode;
        }

        String responseBody() {
            return responseBody;
        }

        void complete(Integer responseStatus, String responseText) {
            statusCode = responseStatus;
            responseBody = responseText;
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
            return socket.getLocalPort();
        } catch (IOException failure) {
            throw new IllegalStateException("Could not reserve a loopback port for fake mail", failure);
        }
    }

    private static ProxySelector directProxySelector() {
        return new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                return List.of(Proxy.NO_PROXY);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException failure) {}
        };
    }
}
