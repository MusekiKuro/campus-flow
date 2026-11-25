package com.campusflow.account;

import static org.junit.jupiter.api.Assertions.*;

import com.campusflow.CampusflowApp;
import com.campusflow.config.AsyncSyncConfiguration;
import com.campusflow.config.DatabaseTestcontainer;
import com.campusflow.config.JacksonHibernateConfiguration;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(
    classes = { CampusflowApp.class, AsyncSyncConfiguration.class, JacksonHibernateConfiguration.class, DatabaseTestcontainer.class },
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = { "campusflow.auth.rate-limit.login=1", "campusflow.auth.rate-limit.trusted-proxy=false" }
)
class AuthRateLimitHttpIT {

    @LocalServerPort
    int port;

    @Test
    void realHttpRequestsIncludingEncodedRouteShareTheSameLimit() throws Exception {
        var client = HttpClient.newHttpClient();
        assertEquals(400, client.send(request("/api/auth/login", "198.51.100.1"), HttpResponse.BodyHandlers.ofString()).statusCode());
        var result = client.send(request("/api/auth/%6cogin", "198.51.100.2"), HttpResponse.BodyHandlers.ofString());
        assertEquals(429, result.statusCode());
        assertTrue(result.body().contains("auth.rateLimited"));
        assertTrue(Long.parseLong(result.headers().firstValue("Retry-After").orElseThrow()) > 0);
    }

    private HttpRequest request(String path, String forwarded) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .header("Content-Type", "application/json")
            .header("X-CampusFlow-Client-IP", forwarded)
            .header("X-Forwarded-For", forwarded)
            .POST(HttpRequest.BodyPublishers.ofString("{}"))
            .build();
    }
}
