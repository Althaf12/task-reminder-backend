package com.eternivity.taskreminder.api;

import com.eternivity.taskreminder.TestDatabase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The whole application on a throwaway MariaDB, called over HTTP. Never the shared database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TaskApiTest {

    private static final String SECRET = "test-only-secret-that-is-long-enough-for-hmac-signing!!";
    private static final String DATABASE_URL = TestDatabase.start();
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> DATABASE_URL);
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "");
        registry.add("jwt.secret", () -> SECRET);
        registry.add("app.cors.allowed-origins", () -> "http://app.test");
        registry.add("spring.cloud.vault.enabled", () -> false);
    }

    record Reply(int status, JsonNode body) {}

    private Reply call(String userId, String method, String path, Object body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (userId != null) b.header("Cookie", "access_token=" + token(userId));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Reply(r.statusCode(), r.body().isEmpty() ? null : JSON.readTree(r.body()));
    }

    private static String token(String userId) {
        return Jwts.builder().subject(userId).claim("type", "access").claim("username", userId)
                .expiration(new Date(System.currentTimeMillis() + 600_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
    }

    private static String newUser() {
        return UUID.randomUUID().toString();
    }

    private String create(String user, Map<String, Object> body) throws Exception {
        Reply r = call(user, "POST", "/api/v1/tasks", body);
        assertThat(r.status()).isEqualTo(201);
        return r.body().get("id").asText();
    }

    @Test
    void healthIsPublicAndTasksNeedSignIn() throws Exception {
        assertThat(call(null, "GET", "/api/health", null).status()).isEqualTo(200);
        assertThat(call(null, "GET", "/api/v1/tasks", null).status()).isEqualTo(401);
    }

    @Test
    void createListCompleteReopenAndDelete() throws Exception {
        String me = newUser();
        assertThat(call(me, "POST", "/api/user", Map.of("email", "me@example.com")).status()).isEqualTo(200);
        String later = create(me, Map.of("title", "  Renew passport ", "dueAt", "2027-03-01T09:00:00Z", "priority", "HIGH"));
        String sooner = create(me, Map.of("title", "Pay rent", "dueAt", "2027-01-01T09:00:00Z"));
        String undated = create(me, Map.of("title", "Read a book"));

        JsonNode open = call(me, "GET", "/api/v1/tasks?status=OPEN", null).body();
        assertThat(open).hasSize(3);
        assertThat(open.get(0).get("id").asText()).isEqualTo(sooner);
        assertThat(open.get(1).get("title").asText()).isEqualTo("Renew passport");
        assertThat(open.get(1).get("priority").asText()).isEqualTo("HIGH");
        assertThat(open.get(2).get("id").asText()).isEqualTo(undated);

        Reply done = call(me, "POST", "/api/v1/tasks/" + sooner + "/complete", null);
        assertThat(done.body().get("status").asText()).isEqualTo("DONE");
        assertThat(done.body().get("completedAt").isNull()).isFalse();
        assertThat(call(me, "GET", "/api/v1/tasks?status=DONE", null).body()).hasSize(1);

        Reply reopened = call(me, "POST", "/api/v1/tasks/" + sooner + "/reopen", null);
        assertThat(reopened.body().get("status").asText()).isEqualTo("OPEN");
        assertThat(reopened.body().get("completedAt").isNull()).isTrue();

        assertThat(call(me, "DELETE", "/api/v1/tasks/" + later, null).status()).isEqualTo(204);
        assertThat(call(me, "GET", "/api/v1/tasks/" + later, null).status()).isEqualTo(404);
        assertThat(call(me, "GET", "/api/v1/tasks", null).body()).hasSize(2);
    }

    @Test
    void anotherUsersTaskIsInvisible() throws Exception {
        String me = newUser();
        String id = create(me, Map.of("title", "Mine"));
        String other = newUser();
        assertThat(call(other, "GET", "/api/v1/tasks/" + id, null).status()).isEqualTo(404);
        assertThat(call(other, "PUT", "/api/v1/tasks/" + id, Map.of("title", "Theirs")).status()).isEqualTo(404);
        assertThat(call(other, "DELETE", "/api/v1/tasks/" + id, null).status()).isEqualTo(404);
        assertThat(call(other, "GET", "/api/v1/tasks", null).body()).isEmpty();
    }

    @Test
    void invalidInputIsRefused() throws Exception {
        String me = newUser();
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", " ")).status()).isEqualTo(400);
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x".repeat(201))).status()).isEqualTo(400);
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "priority", "URGENT")).status()).isEqualTo(400);
        assertThat(call(me, "GET", "/api/v1/tasks/not-a-uuid", null).status()).isEqualTo(400);
    }

    @Test
    void dueRemindersCanBeDismissedAndComeBackWhenRescheduled() throws Exception {
        String me = newUser();
        String past = Instant.now().minus(5, ChronoUnit.MINUTES).toString();
        String future = Instant.now().plus(1, ChronoUnit.DAYS).toString();
        String due = create(me, Map.of("title", "Call the bank", "remindAt", past));
        create(me, Map.of("title", "Not yet", "remindAt", future));
        String finished = create(me, Map.of("title", "Already done", "remindAt", past));
        call(me, "POST", "/api/v1/tasks/" + finished + "/complete", null);

        JsonNode reminders = call(me, "GET", "/api/v1/reminders/due", null).body();
        assertThat(reminders).hasSize(1);
        assertThat(reminders.get(0).get("id").asText()).isEqualTo(due);

        call(me, "POST", "/api/v1/tasks/" + due + "/dismiss-reminder", null);
        assertThat(call(me, "GET", "/api/v1/reminders/due", null).body()).isEmpty();

        // A new reminder time brings it back once that time comes
        Map<String, Object> moved = new HashMap<>(Map.of("title", "Call the bank",
                "remindAt", Instant.now().minus(1, ChronoUnit.MINUTES).toString()));
        call(me, "PUT", "/api/v1/tasks/" + due, moved);
        assertThat(call(me, "GET", "/api/v1/reminders/due", null).body()).hasSize(1);
    }

    @Test
    void timesComeBackAsUtcInstants() throws Exception {
        String me = newUser();
        String id = create(me, Map.of("title", "Meeting", "dueAt", "2027-06-01T14:30:00+05:30"));
        assertThat(call(me, "GET", "/api/v1/tasks/" + id, null).body().get("dueAt").asText()).isEqualTo("2027-06-01T09:00:00Z");
    }
}
