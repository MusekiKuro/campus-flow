package com.campusflow.notification;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Opt-in HTTPS adapter. CONFIRMED means API acceptance, never inbox delivery. */
@Component
@ConditionalOnProperty(name = "campusflow.notifications.email.provider", havingValue = "resend")
public class ResendEmailGateway implements EmailGateway {

    private static final URI ENDPOINT = URI.create("https://api.resend.com/emails");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    // Resend retains keys for 24h. Start the local clock before I/O and reserve a full hour.
    private static final Duration SAFE_IDEMPOTENCY_WINDOW = Duration.ofHours(23);
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9:._-]{1,256}");
    private static final Pattern RECEIPT_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private final String apiKey;
    private final String from;
    private final String identity;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client;

    public ResendEmailGateway(
        @Value("${campusflow.notifications.email.resend.api-key:}") String apiKey,
        @Value("${campusflow.notifications.email.resend.from:}") String from
    ) {
        if (apiKey == null || apiKey.isBlank() || !apiKey.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("A Resend API key is required for the selected email provider");
        }
        if (from == null || from.isBlank() || from.indexOf('@') < 1 || from.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("A verified Resend sender address is required");
        }
        this.apiKey = apiKey;
        this.from = from;
        // Include credential identity as keys may belong to different accounts/deduplication scopes.
        // No credential is persisted, logged, or placed in the envelope.
        identity = "resend-json-v1:" + sha256(ENDPOINT + "\n" + from + "\n" + apiKey);
        client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(new DirectProxySelector())
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    }

    @Override
    public String deliveryIdentity() {
        return identity;
    }

    @Override
    public String deliveryIdentity(String immutableEnvelope) {
        JsonNode envelope = mapper.readTree(immutableEnvelope);
        EmailMessage message = new EmailMessage(
            envelope.path("to").asText(),
            envelope.path("locale").asText(),
            envelope.path("subject").asText(),
            envelope.path("text").asText(),
            envelope.path("html").asText()
        );
        return identity + ":" + sha256(payloadBytes(message));
    }

    @Override
    public boolean requiresBoundEnvelope() {
        return true;
    }

    @Override
    public Duration idempotencyWindow() {
        return SAFE_IDEMPOTENCY_WINDOW;
    }

    @Override
    public Duration requestTimeout() {
        return REQUEST_TIMEOUT;
    }

    @Override
    public EmailSendResult send(EmailMessage message, String idempotencyKey) {
        return sendOutcome(message, idempotencyKey).result();
    }

    @Override
    public EmailSendOutcome sendOutcome(EmailMessage message, String idempotencyKey) {
        if (message == null || idempotencyKey == null || !KEY.matcher(idempotencyKey).matches()) {
            return outcome(EmailSendResult.PERMANENT_FAILURE, "RESEND_INVALID_REQUEST", 0);
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(ENDPOINT)
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Idempotency-Key", idempotencyKey)
                .POST(HttpRequest.BodyPublishers.ofByteArray(payloadBytes(message)))
                .build();
        } catch (RuntimeException invalidRequest) {
            return outcome(EmailSendResult.PERMANENT_FAILURE, "RESEND_INVALID_REQUEST", 0);
        }
        try {
            return mapResponse(client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return outcome(EmailSendResult.UNKNOWN, "RESEND_INTERRUPTED", 30);
        } catch (IOException | RuntimeException uncertainFailure) {
            // Includes timeouts, connection loss and malformed response bodies: acceptance is unknown.
            return outcome(EmailSendResult.UNKNOWN, "RESEND_RESULT_UNKNOWN", 30);
        }
    }

    private EmailSendOutcome mapResponse(HttpResponse<String> response) {
        int status = response.statusCode();
        JsonNode body;
        try {
            body = mapper.readTree(response.body());
        } catch (RuntimeException malformed) {
            return outcome(EmailSendResult.UNKNOWN, "RESEND_MALFORMED_RESPONSE", 30);
        }
        if (body == null || !body.isObject()) return outcome(EmailSendResult.UNKNOWN, "RESEND_MALFORMED_RESPONSE", 30);
        String name = body.path("name").asText();
        if (status == 200 && RECEIPT_ID.matcher(body.path("id").asText()).matches() && !body.has("name")) {
            return outcome(EmailSendResult.CONFIRMED, null, 0);
        }
        if (status == 409) {
            if ("invalid_idempotent_request".equals(name)) {
                // A different payload may already have been accepted under this key. Do not rotate it.
                return outcome(EmailSendResult.RECONCILIATION_REQUIRED, "RESEND_IDEMPOTENCY_PAYLOAD_CONFLICT", 0);
            }
            // A concurrent request can still succeed, so this must never become a known rejection.
            return outcome(
                EmailSendResult.UNKNOWN,
                "concurrent_idempotent_requests".equals(name) ? "RESEND_CONCURRENT_REQUEST" : "RESEND_CONFLICT_UNKNOWN",
                30
            );
        }
        if (status == 429 && List.of("rate_limit_exceeded", "daily_quota_exceeded", "monthly_quota_exceeded").contains(name)) {
            long delay = retryAfterSeconds(response);
            if (delay < 0) return outcome(EmailSendResult.RECONCILIATION_REQUIRED, "RESEND_RETRY_AFTER_OUT_OF_RANGE", 0);
            long minimum = "rate_limit_exceeded".equals(name) ? 60 : 3600;
            return outcome(EmailSendResult.RETRYABLE, "RESEND_QUOTA_OR_RATE_LIMIT", Math.max(minimum, delay));
        }
        // Require a documented rejection shape rather than treating arbitrary proxy HTML/status as definitive.
        if (
            ((status == 400 || status == 401 || status == 403) &&
                List.of(
                    "validation_error",
                    "invalid_idempotency_key",
                    "missing_api_key",
                    "restricted_api_key",
                    "invalid_permission",
                    "suspended_api_key"
                ).contains(name)) ||
            (status == 404 && "not_found".equals(name)) ||
            (status == 405 && "method_not_allowed".equals(name)) ||
            (status == 422 &&
                List.of(
                    "invalid_attachment",
                    "invalid_parameter",
                    "missing_required_field",
                    "missing_required_parameter",
                    "validation_error"
                ).contains(name))
        ) {
            return outcome(EmailSendResult.PERMANENT_FAILURE, "RESEND_REQUEST_REJECTED", 0);
        }
        // 5xx/408, redirects, unexpected success codes or unknown errors can hide an accepted request.
        return outcome(EmailSendResult.UNKNOWN, "RESEND_UNEXPECTED_RESPONSE", 30);
    }

    private long retryAfterSeconds(HttpResponse<?> response) {
        String value = response.headers().firstValue("Retry-After").orElse("");
        if (value.isBlank()) return 60;
        try {
            long seconds = value.matches("[0-9]+")
                ? Long.parseLong(value)
                : Math.max(
                      0,
                      Duration.between(
                          Instant.now(),
                          ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
                      ).toSeconds() + 1
                  );
            // Do not ignore or shorten a server instruction that exceeds our bounded retry scheduler.
            return seconds > Duration.ofDays(31).toSeconds() ? -1 : seconds;
        } catch (RuntimeException invalidHeader) {
            return -1;
        }
    }

    private static EmailSendOutcome outcome(EmailSendResult result, String error, long retryAfterSeconds) {
        return new EmailSendOutcome(result, error, retryAfterSeconds);
    }

    private byte[] payloadBytes(EmailMessage message) {
        // Fixed fields and insertion order are part of resend-json-v1. Never re-render on retry.
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", from);
        payload.put("to", List.of(message.recipientAddress()));
        payload.put("subject", message.subject());
        payload.put("text", message.textBody());
        payload.put("html", message.htmlBody());
        return mapper.writeValueAsBytes(payload);
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required");
        }
    }

    private static final class DirectProxySelector extends ProxySelector {

        @Override
        public List<Proxy> select(URI uri) {
            return List.of(Proxy.NO_PROXY);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure) {}
    }
}
