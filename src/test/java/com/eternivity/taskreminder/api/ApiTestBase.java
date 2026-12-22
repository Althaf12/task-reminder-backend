package com.eternivity.taskreminder.api;

import com.eternivity.taskreminder.TestDatabase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole application on a throwaway MariaDB, called over HTTP. Never the shared database.
 * Every API test class shares this one database and Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class ApiTestBase {

    static final String SECRET = "test-only-secret-that-is-long-enough-for-hmac-signing!!";
    private static final String DATABASE_URL = TestDatabase.start();
    static final ObjectMapper JSON = new ObjectMapper();
    final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> DATABASE_URL);
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "");
        registry.add("jwt.secret", () -> SECRET);
        registry.add("app.cors.allowed-origins", () -> "http://app.test");
        registry.add("app.base-url", () -> "http://app.test");
        registry.add("app.api-url", () -> "http://api.test");
        registry.add("spring.cloud.vault.enabled", () -> false);
        registry.add("app.digest.enabled", () -> false);
        registry.add("app.reminder-email.enabled", () -> false);
    }

    record Reply(int status, JsonNode body, String text, HttpResponse<String> raw) {}

    Reply call(String userId, String method, String path, Object body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (userId != null) b.header("Cookie", "access_token=" + token(userId));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode json = null;
        String contentType = r.headers().firstValue("Content-Type").orElse("");
        if (!r.body().isEmpty() && contentType.contains("json")) json = JSON.readTree(r.body());
        return new Reply(r.statusCode(), json, r.body(), r);
    }

    static String token(String userId) {
        return Jwts.builder().subject(userId).claim("type", "access").claim("username", userId)
                .expiration(new Date(System.currentTimeMillis() + 600_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
    }

    static String newUser() {
        return UUID.randomUUID().toString();
    }

    /** A user who has opened the app, with an email address and a name. */
    String signedUpUser(String name) throws Exception {
        String user = newUser();
        assertThat(call(user, "POST", "/api/user",
                Map.of("email", name.toLowerCase() + "@example.com", "name", name, "timeZone", "Asia/Kolkata")).status())
                .isEqualTo(200);
        return user;
    }

    String create(String user, Map<String, Object> body) throws Exception {
        Reply r = call(user, "POST", "/api/v1/tasks", body);
        assertThat(r.status()).as(String.valueOf(r.body())).isEqualTo(201);
        return r.body().get("id").asText();
    }

    JsonNode task(String user, String id) throws Exception {
        Reply r = call(user, "GET", "/api/v1/tasks/" + id, null);
        assertThat(r.status()).isEqualTo(200);
        return r.body();
    }
}
