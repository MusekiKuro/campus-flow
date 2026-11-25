package com.campusflow.assistant;

import static org.junit.jupiter.api.Assertions.*;

import com.campusflow.CampusflowApp;
import com.campusflow.config.AsyncSyncConfiguration;
import com.campusflow.config.DatabaseTestcontainer;
import com.campusflow.config.JacksonHibernateConfiguration;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
    classes = { CampusflowApp.class, AsyncSyncConfiguration.class, JacksonHibernateConfiguration.class, DatabaseTestcontainer.class },
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
class AssistantBodyLimitHttpIT {

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PasswordEncoder passwords;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    TransactionTemplate tx;

    @Test
    void httpServerLimitsCanonicalAndAlternatePathsBeforeAuthentication() throws Exception {
        var client = HttpClient.newHttpClient();
        for (String path : new String[] {
            "/api/projects/1/assistant/chat",
            "/api/projects/01/assistant/chat",
            "/api/projects/%30%31/assistant/chat",
            "/api/projects/%2B1/ass%69stant/chat",
        }) {
            var result = client.send(request(path, "x".repeat(128 * 1024 + 1)), HttpResponse.BodyHandlers.ofString());
            assertEquals(400, result.statusCode(), path);
            assertTrue(result.body().contains("request.invalid"), path);
        }
        var normal = client.send(request("/api/projects/01/assistant/chat", "{}"), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, normal.statusCode());
    }

    @Test
    void authenticatedChunkedRequestsAreBoundedForAlternateProjectIds() throws Exception {
        String login = "body-limit-" + UUID.randomUUID();
        String email = login + "@example.test";
        String password = "synthetic-password";
        tx.executeWithoutResult(status -> {
            Long userId = jdbc.queryForObject(
                "insert into jhi_user(id,login,password_hash,first_name,last_name,email,activated,lang_key,created_by,created_date) " +
                    "values(nextval('sequence_generator'),?,?,'Test','User',?,true,'en','system',now()) returning id",
                Long.class,
                login,
                passwords.encode(password),
                email
            );
            jdbc.update("insert into jhi_user_authority(user_id,authority_name) values (?,'ROLE_USER')", userId);
        });
        var client = HttpClient.newHttpClient();
        String loginBody = mapper.writeValueAsString(java.util.Map.of("email", email, "password", password));
        var loginResult = client.send(request("/api/auth/login", loginBody), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, loginResult.statusCode());
        String token = mapper.readTree(loginResult.body()).path("token").asString();
        byte[] bytes = ("{\"question\":\"" + "x".repeat(128 * 1024 + 1) + "\",\"locale\":\"en\"}").getBytes(StandardCharsets.UTF_8);
        for (String path : new String[] { "/api/projects/1/assistant/chat", "/api/projects/01/assistant/chat" }) {
            var streamed = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes)))
                .build();
            var result = client.send(streamed, HttpResponse.BodyHandlers.ofString());
            assertEquals(400, result.statusCode(), path);
            assertTrue(result.body().contains("request.invalid"), path);
        }
    }

    private HttpRequest request(String path, String body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    }
}
