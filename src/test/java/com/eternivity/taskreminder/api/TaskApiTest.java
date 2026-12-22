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
import java.util.List;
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
        registry.add("app.digest.enabled", () -> false);
        registry.add("app.reminder-email.enabled", () -> false);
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
    void categoriesAreTheUsersOwnTextAndKeepOneSpelling() throws Exception {
        String me = newUser();
        String office = create(me, Map.of("title", "Send report", "category", "  Office  "));
        create(me, Map.of("title", "Book room", "category", "office"));
        create(me, Map.of("title", "Fix tap", "category", "Household"));
        create(me, Map.of("title", "Read a book", "category", " "));
        create(me, Map.of("title", "Call mum"));

        JsonNode all = call(me, "GET", "/api/v1/tasks", null).body();
        assertThat(all.findValuesAsText("category")).containsExactlyInAnyOrder("Office", "Office", "Household", "null", "null");
        assertThat(call(me, "GET", "/api/v1/categories", null).body().toString()).isEqualTo("[\"Household\",\"Office\"]");
        assertThat(call(newUser(), "GET", "/api/v1/categories", null).body()).isEmpty();

        Map<String, Object> cleared = new HashMap<>(Map.of("title", "Send report"));
        cleared.put("category", null);
        assertThat(call(me, "PUT", "/api/v1/tasks/" + office, cleared).body().get("category").isNull()).isTrue();
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "category", "c".repeat(51))).status()).isEqualTo(400);
    }

    @Test
    void aTaskCanWaitOnOtherTasksWithoutLoopsOrOtherUsersTasks() throws Exception {
        String me = newUser();
        String buy = create(me, Map.of("title", "Buy paint"));
        String tape = create(me, Map.of("title", "Tape the edges"));
        String paint = create(me, Map.of("title", "Paint the room", "dependsOn", List.of(buy)));

        Reply both = call(me, "PUT", "/api/v1/tasks/" + paint, Map.of("title", "Paint the room", "dependsOn", List.of(buy, tape, buy)));
        assertThat(both.status()).isEqualTo(200);
        assertThat(both.body().get("dependsOn").findValuesAsText("title")).containsExactlyInAnyOrder("Buy paint", "Tape the edges");

        call(me, "POST", "/api/v1/tasks/" + buy + "/complete", null);
        JsonNode waiting = call(me, "GET", "/api/v1/tasks/" + paint, null).body().get("dependsOn");
        assertThat(waiting.findValuesAsText("status")).containsExactlyInAnyOrder("DONE", "OPEN");

        // Not on itself, not in a circle, not on someone else's task or one that does not exist
        assertThat(call(me, "PUT", "/api/v1/tasks/" + tape, Map.of("title", "Tape the edges", "dependsOn", List.of(tape))).status()).isEqualTo(400);
        assertThat(call(me, "PUT", "/api/v1/tasks/" + tape, Map.of("title", "Tape the edges", "dependsOn", List.of(paint))).status()).isEqualTo(400);
        String theirs = create(newUser(), Map.of("title", "Theirs"));
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "dependsOn", List.of(theirs))).status()).isEqualTo(400);
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "dependsOn", List.of(UUID.randomUUID().toString()))).status()).isEqualTo(400);

        // Deleting a task it waits on removes the link
        assertThat(call(me, "DELETE", "/api/v1/tasks/" + tape, null).status()).isEqualTo(204);
        assertThat(call(me, "GET", "/api/v1/tasks/" + paint, null).body().get("dependsOn").findValuesAsText("title")).containsExactly("Buy paint");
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
        String due = create(me, Map.of("title", "Call the bank", "reminders", List.of(past, future)));
        create(me, Map.of("title", "Not yet", "reminders", List.of(future)));
        String finished = create(me, Map.of("title", "Already done", "reminders", List.of(past)));
        call(me, "POST", "/api/v1/tasks/" + finished + "/complete", null);

        JsonNode reminders = call(me, "GET", "/api/v1/reminders/due", null).body();
        assertThat(reminders).hasSize(1);
        assertThat(reminders.get(0).get("task").get("id").asText()).isEqualTo(due);
        String reminderId = reminders.get(0).get("id").asText();

        assertThat(call(me, "POST", "/api/v1/reminders/" + reminderId + "/dismiss", null).status()).isEqualTo(200);
        assertThat(call(me, "GET", "/api/v1/reminders/due", null).body()).isEmpty();
        assertThat(call(newUser(), "POST", "/api/v1/reminders/" + reminderId + "/dismiss", null).status()).isEqualTo(404);

        // Saving the task with the same times keeps the dismissed one dismissed
        call(me, "PUT", "/api/v1/tasks/" + due, Map.of("title", "Call the bank", "reminders", List.of(past, future)));
        assertThat(call(me, "GET", "/api/v1/reminders/due", null).body()).isEmpty();
        JsonNode task = call(me, "GET", "/api/v1/tasks/" + due, null).body();
        assertThat(task.get("reminders")).hasSize(2);
        assertThat(task.get("reminders").get(0).get("dismissedAt").isNull()).isFalse();

        // A new time is a new reminder; the times left out are removed
        Map<String, Object> moved = new HashMap<>(Map.of("title", "Call the bank",
                "reminders", List.of(Instant.now().minus(1, ChronoUnit.MINUTES).toString())));
        call(me, "PUT", "/api/v1/tasks/" + due, moved);
        assertThat(call(me, "GET", "/api/v1/reminders/due", null).body()).hasSize(1);
        assertThat(call(me, "GET", "/api/v1/tasks/" + due, null).body().get("reminders")).hasSize(1);
    }

    @Test
    void remindersAreLimitedAndDeduplicated() throws Exception {
        String me = newUser();
        String at = "2027-01-01T09:00:00Z";
        String id = create(me, Map.of("title", "Twice", "reminders", List.of(at, at, "2027-01-01T09:00:00.400Z")));
        assertThat(call(me, "GET", "/api/v1/tasks/" + id, null).body().get("reminders")).hasSize(1);
        List<String> eleven = java.util.stream.IntStream.range(0, 11)
                .mapToObj(i -> Instant.parse(at).plusSeconds(60L * i).toString()).toList();
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "Too many", "reminders", eleven)).status()).isEqualTo(400);
    }

    @Test
    void preferencesFollowTheBrowserZoneAndCanTurnTheEmailOff() throws Exception {
        String me = newUser();
        call(me, "POST", "/api/user", Map.of("email", "me@example.com", "timeZone", "Europe/London"));
        JsonNode prefs = call(me, "GET", "/api/v1/preferences", null).body();
        assertThat(prefs.get("timeZone").asText()).isEqualTo("Europe/London");
        assertThat(prefs.get("dailyDigest").asBoolean()).isTrue();
        assertThat(prefs.get("digestTime").asText()).isEqualTo("09:00:00");

        JsonNode off = call(me, "PUT", "/api/v1/preferences", Map.of("dailyDigest", false)).body();
        assertThat(off.get("dailyDigest").asBoolean()).isFalse();
        assertThat(off.get("reminderEmail").asBoolean()).isTrue();
        JsonNode quiet = call(me, "PUT", "/api/v1/preferences", Map.of("reminderEmail", false)).body();
        assertThat(quiet.get("reminderEmail").asBoolean()).isFalse();
        assertThat(quiet.get("dailyDigest").asBoolean()).isFalse();
        assertThat(off.get("timeZone").asText()).isEqualTo("Europe/London");
        assertThat(call(me, "PUT", "/api/v1/preferences", Map.of("timeZone", "Mars/Olympus")).status()).isEqualTo(400);

        // A bad zone from the browser is ignored rather than refused
        assertThat(call(me, "POST", "/api/user", Map.of("email", "me@example.com", "timeZone", "nonsense")).status()).isEqualTo(200);
        assertThat(call(me, "GET", "/api/v1/preferences", null).body().get("timeZone").asText()).isEqualTo("Europe/London");
    }

    @Test
    void fontSizeIsSmallUntilChangedAndOnlyTakesSmallMediumOrLarge() throws Exception {
        String me = newUser();
        assertThat(call(me, "GET", "/api/v1/preferences", null).body().get("fontSize").asText()).isEqualTo("S");

        JsonNode large = call(me, "PUT", "/api/v1/preferences", Map.of("fontSize", "L")).body();
        assertThat(large.get("fontSize").asText()).isEqualTo("L");
        assertThat(large.get("dailyDigest").asBoolean()).isTrue();
        assertThat(call(me, "GET", "/api/v1/preferences", null).body().get("fontSize").asText()).isEqualTo("L");

        assertThat(call(me, "PUT", "/api/v1/preferences", Map.of("fontSize", "XL")).status()).isEqualTo(400);
        assertThat(call(me, "GET", "/api/v1/preferences", null).body().get("fontSize").asText()).isEqualTo("L");
    }

    @Test
    void timesComeBackAsUtcInstants() throws Exception {
        String me = newUser();
        String id = create(me, Map.of("title", "Meeting", "dueAt", "2027-06-01T14:30:00+05:30"));
        assertThat(call(me, "GET", "/api/v1/tasks/" + id, null).body().get("dueAt").asText()).isEqualTo("2027-06-01T09:00:00Z");
    }
}
