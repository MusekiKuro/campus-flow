package com.campusflow.notification;

import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** HTTP adapter for the local CampusFlow fake mail fixture. */
@Component
@ConditionalOnProperty(name = "campusflow.notifications.email.provider", havingValue = "local-fake", matchIfMissing = true)
public class HttpEmailGateway implements EmailGateway {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9:._-]{1,255}");

    private final URI baseUri;
    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    public HttpEmailGateway(@Value("${campusflow.notifications.email.gateway-uri:http://127.0.0.1:8787}") URI baseUri) {
        this.baseUri = validateBaseUri(baseUri);
        client = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(new DirectProxySelector())
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    }

    @Override
    public EmailSendResult send(EmailMessage message, String idempotencyKey) {
        if (message == null) throw new IllegalArgumentException("Email message is required");
        String key = validateIdempotencyKey(idempotencyKey);
        try {
            byte[] body = mapper.writeValueAsBytes(
                Map.of(
                    "to",
                    message.recipientAddress(),
                    "subject",
                    message.subject(),
                    "text",
                    message.textBody(),
                    "html",
                    message.htmlBody(),
                    "locale",
                    message.locale()
                )
            );
            HttpRequest request = HttpRequest.newBuilder(endpoint("/v1/emails"))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return mapResponse(response, key);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return EmailSendResult.UNKNOWN;
        } catch (IOException | RuntimeException failure) {
            return EmailSendResult.UNKNOWN;
        }
    }

    @Override
    public Duration idempotencyWindow() {
        HttpRequest request = HttpRequest.newBuilder(endpoint("/__fixture/status"))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .GET()
            .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException(
                "Fixture status endpoint returned HTTP " + response.statusCode()
            );
            JsonNode status = mapper.readTree(response.body());
            if (
                !"ready".equals(status.path("status").asText()) ||
                status.path("outboundDelivery").asBoolean(true) ||
                !"memory-only".equals(status.path("persistence").asText())
            ) {
                throw new IllegalStateException("Gateway is not the expected local fake mail fixture");
            }
            long windowMillis = status.path("idempotencyWindowMs").asLong(0);
            if (windowMillis <= 0) throw new IllegalStateException("Fixture reported an invalid idempotency window");
            return Duration.ofMillis(windowMillis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Could not read the fake gateway idempotency window", interrupted);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read the fake gateway idempotency window", failure);
        }
    }

    @Override
    public Duration requestTimeout() {
        return REQUEST_TIMEOUT;
    }

    private EmailSendResult mapResponse(HttpResponse<String> response, String requestedKey) {
        int statusCode = response.statusCode();
        if (statusCode == 401 || statusCode == 403 || statusCode == 422) return EmailSendResult.PERMANENT_FAILURE;
        if (statusCode == 503) return EmailSendResult.RETRYABLE;
        if (statusCode != 200 && statusCode != 202) return EmailSendResult.UNKNOWN;

        try {
            JsonNode receipt = mapper.readTree(response.body());
            if (
                receipt == null ||
                !"CONFIRMED".equals(receipt.path("outcome").asText()) ||
                receipt.path("httpStatus").asInt(-1) != statusCode ||
                !requestedKey.equals(receipt.path("idempotencyKey").asText()) ||
                receipt.path("messageId").asText().isBlank() ||
                !receipt.path("deduplicated").isBoolean()
            ) {
                return EmailSendResult.UNKNOWN;
            }
            boolean deduplicated = receipt.path("deduplicated").asBoolean();
            if ((statusCode == 202 && deduplicated) || (statusCode == 200 && !deduplicated)) return EmailSendResult.UNKNOWN;
            Instant.parse(receipt.path("acceptedAt").asText());
            return EmailSendResult.CONFIRMED;
        } catch (RuntimeException malformedReceipt) {
            return EmailSendResult.UNKNOWN;
        }
    }

    private URI endpoint(String path) {
        return baseUri.resolve(path);
    }

    private static URI validateBaseUri(URI uri) {
        if (
            uri == null ||
            !"http".equalsIgnoreCase(uri.getScheme()) ||
            !"127.0.0.1".equals(uri.getHost()) ||
            uri.getPort() < 1 ||
            uri.getPort() > 65535 ||
            uri.getRawUserInfo() != null ||
            uri.getRawQuery() != null ||
            uri.getRawFragment() != null ||
            !(uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))
        ) {
            throw new IllegalArgumentException("The fake mail gateway must use a direct 127.0.0.1 HTTP URI with a port");
        }
        return URI.create("http://127.0.0.1:" + uri.getPort());
    }

    private static String validateIdempotencyKey(String key) {
        if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                "Idempotency key must contain 1-255 ASCII letters, digits, colon, dot, underscore, or hyphen"
            );
        }
        return key;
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
