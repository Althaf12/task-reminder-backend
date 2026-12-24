package com.eternivity.taskreminder.api;

import com.eternivity.taskreminder.security.TokenCipher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Google Calendar sync against a stand-in for Google's OAuth and Calendar APIs. */
class GoogleCalendarApiTest extends ApiTestBase {

    /** The stand-in Google: tokens, one calendar per connect, and its events. */
    static final class FakeGoogle {
        final HttpServer server;
        final Map<String, JsonNode> events = new ConcurrentHashMap<>();
        final List<String> calls = new CopyOnWriteArrayList<>();
        final AtomicInteger ids = new AtomicInteger();
        volatile boolean refreshRefused;

        FakeGoogle() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        private void handle(HttpExchange ex) throws IOException {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(method + " " + path);
            try {
                if (path.equals("/token")) {
                    Map<String, String> form = form(body);
                    if ("authorization_code".equals(form.get("grant_type")) && "good".equals(form.get("code"))) {
                        String idToken = "x." + Base64.getUrlEncoder().withoutPadding()
                                .encodeToString("{\"email\":\"asha@gmail.com\"}".getBytes(StandardCharsets.UTF_8)) + ".y";
                        reply(ex, 200, "{\"access_token\":\"at1\",\"expires_in\":3600,\"refresh_token\":\"rt1\",\"id_token\":\"" + idToken + "\"}");
                    } else if ("refresh_token".equals(form.get("grant_type")) && "rt1".equals(form.get("refresh_token")) && !refreshRefused) {
                        reply(ex, 200, "{\"access_token\":\"at2\",\"expires_in\":3600}");
                    } else {
                        reply(ex, 400, "{\"error\":\"invalid_grant\"}");
                    }
                    return;
                }
                if (path.equals("/revoke")) {
                    reply(ex, 200, "{}");
                    return;
                }
                if (!String.valueOf(ex.getRequestHeaders().getFirst("Authorization")).startsWith("Bearer at")) {
                    reply(ex, 401, "{}");
                    return;
                }
                if (method.equals("POST") && path.equals("/calendar/v3/calendars")) {
                    reply(ex, 200, "{\"id\":\"cal1\"}");
                } else if (method.equals("DELETE") && path.equals("/calendar/v3/calendars/cal1")) {
                    reply(ex, 204, "");
                } else if (method.equals("POST") && path.equals("/calendar/v3/calendars/cal1/events")) {
                    String id = "ev" + ids.incrementAndGet();
                    ObjectNode event = (ObjectNode) JSON.readTree(body);
                    event.put("id", id);
                    events.put(id, event);
                    reply(ex, 200, event.toString());
                } else if (path.startsWith("/calendar/v3/calendars/cal1/events/")) {
                    String id = path.substring(path.lastIndexOf('/') + 1);
                    if (!events.containsKey(id)) {
                        reply(ex, 404, "{}");
                    } else if (method.equals("PUT")) {
                        ObjectNode event = (ObjectNode) JSON.readTree(body);
                        event.put("id", id);
                        events.put(id, event);
                        reply(ex, 200, event.toString());
                    } else {
                        events.remove(id);
                        reply(ex, 204, "");
                    }
                } else {
                    reply(ex, 404, "{}");
                }
            } catch (RuntimeException e) {
                reply(ex, 500, "{}");
            }
        }

        private static Map<String, String> form(String body) {
            Map<String, String> out = new HashMap<>();
            for (String pair : body.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) out.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
            return out;
        }

        private static void reply(HttpExchange ex, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
            if (status != 204) ex.getResponseBody().write(bytes);
            ex.close();
        }
    }

    static final FakeGoogle GOOGLE;

    static {
        try {
            GOOGLE = new FakeGoogle();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void google(DynamicPropertyRegistry registry) {
        registry.add("app.token-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
        registry.add("app.google.client-id", () -> "client-123");
        registry.add("app.google.client-secret", () -> "secret-456");
        registry.add("app.google.auth-url", () -> GOOGLE.url() + "/auth");
        registry.add("app.google.token-url", () -> GOOGLE.url() + "/token");
        registry.add("app.google.revoke-url", () -> GOOGLE.url() + "/revoke");
        registry.add("app.google.api-url", () -> GOOGLE.url() + "/calendar/v3");
        registry.add("app.google.sync-enabled", () -> true);
    }

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        GOOGLE.events.clear();
        GOOGLE.refreshRefused = false;
    }

    private static Map<String, String> query(String url) {
        Map<String, String> out = new HashMap<>();
        for (String pair : URI.create(url).getRawQuery().split("&")) {
            int eq = pair.indexOf('=');
            out.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return out;
    }

    private String connect(String me) throws Exception {
        String url = call(me, "GET", "/api/v1/google/connect", null).body().get("url").asText();
        String state = query(url).get("state");
        Reply back = call(me, "GET", "/api/v1/google/callback?code=good&state=" + state, null);
        assertThat(back.status()).isEqualTo(302);
        assertThat(back.raw().headers().firstValue("Location").orElse("")).isEqualTo("http://app.test/profile?google=connected");
        return state;
    }

    private static void eventually(Supplier<Boolean> check) throws InterruptedException {
        for (int i = 0; i < 100 && !check.get(); i++) Thread.sleep(100);
        assertThat(check.get()).isTrue();
    }

    private static JsonNode onlyEvent() {
        assertThat(GOOGLE.events).hasSize(1);
        return GOOGLE.events.values().iterator().next();
    }

    @Test
    void connectingAsksGoogleForOnlyTheAppsOwnCalendars() throws Exception {
        String me = signedUpUser("Asha");
        JsonNode google = call(me, "GET", "/api/v1/integrations", null).body().get("google");
        assertThat(google.get("available").asBoolean()).isTrue();
        assertThat(google.get("connected").asBoolean()).isFalse();

        Map<String, String> q = query(call(me, "GET", "/api/v1/google/connect", null).body().get("url").asText());
        assertThat(q.get("client_id")).isEqualTo("client-123");
        assertThat(q.get("redirect_uri")).isEqualTo("http://api.test/api/v1/google/callback");
        assertThat(q.get("scope")).contains("https://www.googleapis.com/auth/calendar.app.created").doesNotContain("calendar.events");
        assertThat(q.get("access_type")).isEqualTo("offline");
        assertThat(q.get("response_type")).isEqualTo("code");

        connect(me);
        google = call(me, "GET", "/api/v1/integrations", null).body().get("google");
        assertThat(google.get("connected").asBoolean()).isTrue();
        assertThat(google.get("email").asText()).isEqualTo("asha@gmail.com");
        assertThat(google.get("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void aCallbackForSomeoneElseOrWithABadStateIsRefused() throws Exception {
        String asha = signedUpUser("Asha");
        String ben = signedUpUser("Ben");
        String state = query(call(asha, "GET", "/api/v1/google/connect", null).body().get("url").asText()).get("state");

        // Ben following Asha's link would put Asha's tasks in Ben's calendar
        assertThat(call(ben, "GET", "/api/v1/google/callback?code=good&state=" + state, null)
                .raw().headers().firstValue("Location").orElse("")).isEqualTo("http://app.test/profile?google=error");
        assertThat(call(asha, "GET", "/api/v1/google/callback?code=good&state=" + state + "x", null)
                .raw().headers().firstValue("Location").orElse("")).isEqualTo("http://app.test/profile?google=error");
        assertThat(call(asha, "GET", "/api/v1/google/callback?code=bad&state=" + state, null)
                .raw().headers().firstValue("Location").orElse("")).isEqualTo("http://app.test/profile?google=error");
        assertThat(call(asha, "GET", "/api/v1/google/callback?error=access_denied&state=" + state, null)
                .raw().headers().firstValue("Location").orElse("")).isEqualTo("http://app.test/profile?google=cancelled");
        assertThat(call(null, "GET", "/api/v1/google/callback?code=good&state=" + state, null)
                .raw().headers().firstValue("Location").orElse("")).isEqualTo("http://app.test/profile?google=error");
        assertThat(call(asha, "GET", "/api/v1/integrations", null).body().get("google").get("connected").asBoolean()).isFalse();
    }

    @Test
    void tasksWithATimeBecomeEventsThatFollowTheTask() throws Exception {
        String me = signedUpUser("Asha");
        connect(me);
        Instant due = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        String id = create(me, Map.of("title", "Dentist", "dueAt", due.toString(), "notes", "Bring the card",
                "reminders", List.of(due.minus(1, ChronoUnit.HOURS).toString(), due.minus(15, ChronoUnit.MINUTES).toString())));
        create(me, Map.of("title", "No time, so no event"));

        eventually(() -> GOOGLE.events.size() == 1);
        JsonNode event = onlyEvent();
        String eventId = event.get("id").asText();
        assertThat(event.get("summary").asText()).isEqualTo("Dentist");
        assertThat(event.get("description").asText()).startsWith("Bring the card");
        assertThat(Instant.parse(event.get("start").get("dateTime").asText())).isEqualTo(due);
        assertThat(event.get("start").get("timeZone").asText()).isEqualTo("Asia/Kolkata");
        assertThat(event.get("reminders").get("useDefault").asBoolean()).isFalse();
        assertThat(event.get("reminders").get("overrides").toString()).contains("\"minutes\":15").contains("\"minutes\":60");

        call(me, "PUT", "/api/v1/tasks/" + id, Map.of("title", "Dentist at 4", "dueAt", due.toString()));
        eventually(() -> GOOGLE.events.containsKey(eventId) && GOOGLE.events.get(eventId).get("summary").asText().equals("Dentist at 4"));

        call(me, "POST", "/api/v1/tasks/" + id + "/complete", null);
        eventually(GOOGLE.events::isEmpty);

        create(me, Map.of("title", "Gym", "dueAt", due.toString(), "repeat", Map.of("unit", "WEEK", "every", 1)));
        eventually(() -> GOOGLE.events.size() == 1);
        assertThat(onlyEvent().get("recurrence").get(0).asText()).isEqualTo("RRULE:FREQ=WEEKLY");
    }

    @Test
    void aRefusedTokenMarksTheConnectionBrokenAndDisconnectingCleansUp() throws Exception {
        String me = signedUpUser("Asha");
        connect(me);
        String due = Instant.now().plus(1, ChronoUnit.DAYS).toString();
        create(me, Map.of("title", "Pay bills", "dueAt", due));
        eventually(() -> GOOGLE.events.size() == 1);

        // The manual sync answers with the state afterwards
        JsonNode synced = call(me, "POST", "/api/v1/google/sync", null).body();
        assertThat(synced.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(synced.get("lastSyncAt").isNull()).isFalse();

        assertThat(call(me, "DELETE", "/api/v1/google", null).status()).isEqualTo(204);
        assertThat(GOOGLE.calls).contains("POST /revoke", "DELETE /calendar/v3/calendars/cal1");
        assertThat(call(me, "GET", "/api/v1/integrations", null).body().get("google").get("connected").asBoolean()).isFalse();

        String other = signedUpUser("Ben");
        connect(other);
        GOOGLE.refreshRefused = true;
        // Each sync asks Google for a fresh access token, which is where a withdrawn consent shows
        call(other, "POST", "/api/v1/google/sync", null);
        assertThat(call(other, "GET", "/api/v1/integrations", null).body().get("google").get("status").asText()).isEqualTo("BROKEN");
    }

    /** Connects, waits for the first sync to finish, then leaves a token made with another key, as after the key was replaced. */
    private void connectWithUnreadableToken(String me) throws Exception {
        connect(me);
        eventually(() -> jdbc.queryForObject("SELECT COUNT(*) FROM google_connections WHERE user_id = ? AND last_sync_at IS NOT NULL",
                Integer.class, me) == 1);
        String otherKey = Base64.getEncoder().encodeToString("another key of exactly 32 bytes!".getBytes(StandardCharsets.UTF_8));
        jdbc.update("UPDATE google_connections SET refresh_token_enc = ? WHERE user_id = ?", new TokenCipher(otherKey).encrypt("rt1"), me);
    }

    @Test
    void aTokenThatCannotBeReadAsksToConnectAgain() throws Exception {
        String me = signedUpUser("Asha");
        connectWithUnreadableToken(me);
        assertThat(call(me, "POST", "/api/v1/google/sync", null).body().get("status").asText()).isEqualTo("BROKEN");

        connect(me);
        assertThat(call(me, "POST", "/api/v1/google/sync", null).body().get("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void aConnectionWhoseTokenCannotBeReadCanBeDisconnected() throws Exception {
        String me = signedUpUser("Asha");
        connectWithUnreadableToken(me);
        assertThat(call(me, "DELETE", "/api/v1/google", null).status()).isEqualTo(204);
        assertThat(call(me, "GET", "/api/v1/integrations", null).body().get("google").get("connected").asBoolean()).isFalse();
    }
}
