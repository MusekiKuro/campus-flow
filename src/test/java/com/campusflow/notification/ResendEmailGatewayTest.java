package com.campusflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class ResendEmailGatewayTest {

    private final ObjectMapper json = new ObjectMapper();
    private HttpClient http;
    private ResendEmailGateway gateway;

    @BeforeEach
    void setUp() {
        http = mock(HttpClient.class);
        gateway = new ResendEmailGateway("re_synthetic_test_key", "CampusFlow <notifications@example.test>");
        // Replace only the transport: never connect to the real provider or use a real credential.
        ReflectionTestUtils.setField(gateway, "client", http);
    }

    @Test
    void sendsTheSameImmutablePayloadAndKeyOnRetry() throws Exception {
        respond(200, "{\"id\":\"synthetic-message-1\"}", Map.of());
        EmailMessage message = message();

        assertThat(gateway.sendOutcome(message, "event-1:7:EMAIL").result()).isEqualTo(EmailSendResult.CONFIRMED);
        assertThat(gateway.sendOutcome(message, "event-1:7:EMAIL").result()).isEqualTo(EmailSendResult.CONFIRMED);

        ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(2)).send(requests.capture(), any());
        HttpRequest first = requests.getAllValues().get(0);
        HttpRequest retry = requests.getAllValues().get(1);
        assertThat(first.uri().toString()).isEqualTo("https://api.resend.com/emails");
        assertThat(first.timeout()).contains(Duration.ofSeconds(10));
        assertThat(first.headers().firstValue("Authorization")).contains("Bearer re_synthetic_test_key");
        assertThat(first.headers().firstValue("Idempotency-Key")).contains("event-1:7:EMAIL");
        assertThat(retry.headers().firstValue("Idempotency-Key")).contains("event-1:7:EMAIL");
        byte[] body = requestBody(first);
        assertThat(requestBody(retry)).isEqualTo(body);
        var content = json.readTree(new String(body, StandardCharsets.UTF_8));
        assertThat(content.path("from").asText()).isEqualTo("CampusFlow <notifications@example.test>");
        assertThat(content.path("to").get(0).asText()).isEqualTo("student@example.test");
        assertThat(content.path("subject").asText()).isEqualTo("CampusFlow notice");
        assertThat(content.path("text").asText()).isEqualTo("Generic notice");
        assertThat(content.path("html").asText()).isEqualTo("<p>Generic notice</p>");
    }

    @Test
    void bindsPayloadSenderAndCredentialWithoutStoringTheCredential() {
        String envelope =
            "{\"to\":\"student@example.test\",\"locale\":\"en\",\"subject\":\"CampusFlow notice\"," +
            "\"text\":\"Generic notice\",\"html\":\"<p>Generic notice</p>\"}";
        String sameWithMetadata = envelope.substring(0, envelope.length() - 1) + ",\"_deliveryGateway\":\"ignored\"}";
        String original = gateway.deliveryIdentity(envelope);
        assertThat(gateway.deliveryIdentity(sameWithMetadata)).isEqualTo(original);
        assertThat(gateway.deliveryIdentity(envelope.replace("Generic notice", "Changed notice"))).isNotEqualTo(original);
        assertThat(
            new ResendEmailGateway("re_other_synthetic_key", "CampusFlow <notifications@example.test>").deliveryIdentity(envelope)
        ).isNotEqualTo(original);
        assertThat(new ResendEmailGateway("re_synthetic_test_key", "other@example.test").deliveryIdentity(envelope)).isNotEqualTo(original);
        assertThat(original).doesNotContain("re_synthetic_test_key", "student@example.test", "notifications@example.test");
        assertThat(gateway.requiresBoundEnvelope()).isTrue();
        assertThat(gateway.idempotencyWindow()).isEqualTo(Duration.ofHours(23));
    }

    @Test
    void treatsIdempotencyConflictsAccordingToProviderOutcome() throws Exception {
        respond(409, "{\"name\":\"concurrent_idempotent_requests\"}", Map.of());
        EmailSendOutcome concurrent = gateway.sendOutcome(message(), "event-1:7:EMAIL");
        assertThat(concurrent.result()).isEqualTo(EmailSendResult.UNKNOWN);
        assertThat(concurrent.retryAfterSeconds()).isPositive();

        respond(409, "{\"name\":\"invalid_idempotent_request\"}", Map.of());
        EmailSendOutcome conflict = gateway.sendOutcome(message(), "event-1:7:EMAIL");
        assertThat(conflict.result()).isEqualTo(EmailSendResult.RECONCILIATION_REQUIRED);
        assertThat(conflict.retryAfterSeconds()).isZero();
    }

    @Test
    void respectsRateLimitsAndStopsOnAnInvalidRetryAfter() throws Exception {
        respond(429, "{\"name\":\"rate_limit_exceeded\"}", Map.of("Retry-After", List.of("125")));
        EmailSendOutcome rateLimited = gateway.sendOutcome(message(), "event-1:7:EMAIL");
        assertThat(rateLimited.result()).isEqualTo(EmailSendResult.RETRYABLE);
        assertThat(rateLimited.retryAfterSeconds()).isEqualTo(125);

        respond(429, "{\"name\":\"daily_quota_exceeded\"}", Map.of("Retry-After", List.of("5")));
        assertThat(gateway.sendOutcome(message(), "event-1:7:EMAIL").retryAfterSeconds()).isEqualTo(3600);

        respond(429, "{\"name\":\"rate_limit_exceeded\"}", Map.of("Retry-After", List.of("not-a-date")));
        assertThat(gateway.sendOutcome(message(), "event-1:7:EMAIL").result()).isEqualTo(EmailSendResult.RECONCILIATION_REQUIRED);
    }

    @Test
    void neverTreatsUncertainResponsesOrTransportFailureAsConfirmed() throws Exception {
        for (int status : new int[] { 201, 302, 408, 500, 503 }) {
            respond(status, "{\"id\":\"synthetic-message-1\"}", Map.of());
            assertThat(gateway.sendOutcome(message(), "event-1:7:EMAIL").result()).as("HTTP %s", status).isEqualTo(EmailSendResult.UNKNOWN);
        }
        respond(200, "{\"id\":\"\"}", Map.of());
        assertThat(gateway.sendOutcome(message(), "event-1:7:EMAIL").result()).isEqualTo(EmailSendResult.UNKNOWN);
        respond(200, "not-json", Map.of());
        assertThat(gateway.sendOutcome(message(), "event-1:7:EMAIL").result()).isEqualTo(EmailSendResult.UNKNOWN);
        when(http.send(any(HttpRequest.class), any())).thenThrow(new IOException("synthetic response loss"));
        assertThat(gateway.sendOutcome(message(), "event-1:7:EMAIL").result()).isEqualTo(EmailSendResult.UNKNOWN);
    }

    @Test
    void rejectsInvalidConfigurationAndRequestKeysWithoutNetworkCalls() {
        assertThatThrownBy(() -> new ResendEmailGateway("", "notifications@example.test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResendEmailGateway("re_synthetic", "invalid-sender")).isInstanceOf(IllegalArgumentException.class);
        assertThat(gateway.sendOutcome(message(), "bad key with spaces").result()).isEqualTo(EmailSendResult.PERMANENT_FAILURE);
        verifyNoInteractions(http);
    }

    @SuppressWarnings("unchecked")
    private void respond(int status, String body, Map<String, List<String>> headers) throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(headers, (name, value) -> true));
        when(http.send(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(response);
    }

    private static EmailMessage message() {
        return new EmailMessage("student@example.test", "en", "CampusFlow notice", "Generic notice", "<p>Generic notice</p>");
    }

    private static byte[] requestBody(HttpRequest request) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        request.bodyPublisher().orElseThrow().subscribe(
            new Flow.Subscriber<ByteBuffer>() {
                @Override
                public void onSubscribe(Flow.Subscription subscription) {
                    subscription.request(Long.MAX_VALUE);
                }

                @Override
                public void onNext(ByteBuffer buffer) {
                    byte[] chunk = new byte[buffer.remaining()];
                    buffer.get(chunk);
                    bytes.writeBytes(chunk);
                }

                @Override
                public void onError(Throwable error) {
                    failure.set(error);
                    done.countDown();
                }

                @Override
                public void onComplete() {
                    done.countDown();
                }
            }
        );
        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(failure.get()).isNull();
        return bytes.toByteArray();
    }
}
