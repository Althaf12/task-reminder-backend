package com.eternivity.taskreminder.api;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class AccountErasureApiTest extends ApiTestBase {

    @Autowired
    JdbcTemplate jdbc;

    private String list(String owner, String name) throws Exception {
        return call(owner, "POST", "/api/v1/lists", Map.of("name", name)).body().get("id").asText();
    }

    private void join(String owner, String list, String member) throws Exception {
        String token = call(owner, "POST", "/api/v1/lists/" + list + "/invite", null).body().get("token").asText();
        assertThat(call(member, "POST", "/api/v1/lists/join", Map.of("token", token)).status()).isEqualTo(200);
    }

    /** A row in every table that belongs to a user. Returns the calendar feed's path. */
    private String fill(String user) throws Exception {
        String paint = create(user, Map.of("title", "Buy paint", "reminders", List.of(Instant.now().plusSeconds(3600).toString())));
        String room = create(user, Map.of("title", "Paint the room", "listId", list(user, "Flat")));
        jdbc.update("INSERT INTO task_dependencies (task_id, depends_on_id) VALUES (?, ?)", room, paint);
        jdbc.update("INSERT INTO task_checklist_items (id, task_id, title, position) VALUES (UUID(), ?, 'Blue', 0)", paint);
        jdbc.update("INSERT INTO email_digests (user_id, digest_date, status, updated_at) VALUES (?, CURRENT_DATE, 'SENT', NOW())", user);
        jdbc.update("INSERT INTO google_connections (user_id, refresh_token_enc, status, created_at, updated_at)"
                + " VALUES (?, 'unreadable', 'BROKEN', NOW(), NOW())", user);
        jdbc.update("INSERT INTO google_events (user_id, task_id, event_id, content_hash, updated_at) VALUES (?, ?, 'e', 'h', NOW())", user, paint);
        String url = call(user, "POST", "/api/v1/feed", null).body().get("url").asText();
        return url.substring(url.indexOf("/api/"));
    }

    @Test
    void eraseRemovesEveryRowOfThatUserAndNobodyElses() throws Exception {
        fill(signedUpUser("Ben"));
        Map<String, Long> before = rows();
        String leaving = signedUpUser("Asha");
        fill(leaving);
        Map<String, Long> filled = rows();
        for (String table : before.keySet()) {
            assertThat(filled.get(table)).as(table + " is part of this test").isGreaterThan(before.get(table));
        }

        // Its Google key cannot be read here, which must not keep the data alive
        account("erase", leaving, 204);
        assertThat(rows()).isEqualTo(before);
        account("erase", leaving, 204);
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void sharedListsKeepWhatBelongsToOthers() throws Exception {
        String asha = signedUpUser("Asha");
        String ben = signedUpUser("Ben");
        String hers = list(asha, "Asha's");
        join(asha, hers, ben);
        create(asha, Map.of("title", "Nobody's yet", "listId", hers));
        String given = create(asha, Map.of("title", "Given to Ben", "listId", hers, "assigneeId", ben));
        String bens = create(ben, Map.of("title", "Ben's own", "listId", hers));
        String his = list(ben, "Ben's");
        join(ben, his, asha);
        String added = create(asha, Map.of("title", "Added by Asha", "listId", his));
        String ticked = create(ben, Map.of("title", "Ticked by Asha", "listId", his));
        assertThat(call(asha, "POST", "/api/v1/tasks/" + ticked + "/complete", null).status()).isEqualTo(200);

        account("erase", asha, 204);

        assertThat(task(ben, given).get("ownerId").asText()).isEqualTo(ben);
        assertThat(task(ben, bens).get("ownerId").asText()).isEqualTo(ben);
        assertThat(task(ben, added).get("ownerId").asText()).isEqualTo(ben);
        assertThat(task(ben, ticked).get("status").asText()).isEqualTo("DONE");
        JsonNode lists = call(ben, "GET", "/api/v1/lists", null).body();
        assertThat(lists).hasSize(1);
        assertThat(lists.get(0).get("members")).hasSize(1);
        for (String column : List.of("user_id", "assignee_id", "completed_by")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tasks WHERE " + column + " = ?", Long.class, asha)).as(column).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tasks WHERE title = ?", Long.class, "Nobody's yet")).isZero();
    }

    @Test
    void theFeedStopsWhileTheAccountIsClosingAndComesBackIfItIsKept() throws Exception {
        String user = signedUpUser("Asha");
        String feed = fill(user);
        assertThat(call(null, "GET", feed, null).status()).isEqualTo(200);
        account("pause", user, 204);
        assertThat(call(user, "POST", "/api/user", Map.of("email", "asha@example.com")).status()).isEqualTo(200);
        assertThat(call(null, "GET", feed, null).status()).as("a tab left open does not undo it").isEqualTo(404);
        account("resume", user, 204);
        assertThat(call(null, "GET", feed, null).status()).isEqualTo(200);
    }

    @Test
    void onlyAuthsOwnTokenForThatActionWorks() throws Exception {
        String user = signedUpUser("Asha");
        Map<String, Long> before = rows();
        assertThat(account("erase", null)).isEqualTo(401);
        assertThat(account("erase", "nonsense")).isEqualTo(401);
        assertThat(account("erase", serviceToken(user, "access", "erase"))).as("a sign-in token").isEqualTo(401);
        assertThat(account("erase", serviceToken(user, "account_service", "pause"))).as("a token to pause").isEqualTo(401);
        assertThat(rows()).isEqualTo(before);
    }

    /** How many rows each table has, so a leftover anywhere shows, also in tables added later. */
    private Map<String, Long> rows() {
        Map<String, Long> out = new TreeMap<>();
        for (String t : jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()"
                + " AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history'", String.class)) {
            out.put(t, jdbc.queryForObject("SELECT COUNT(*) FROM `" + t + "`", Long.class));
        }
        return out;
    }

    private static String serviceToken(String userId, String type, String action) {
        return Jwts.builder().subject(userId).claim("type", type).claim("action", action)
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
    }

    private int account(String path, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/internal/account/" + path))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private void account(String action, String userId, int expected) throws Exception {
        assertThat(account(action, serviceToken(userId, "account_service", action))).isEqualTo(expected);
    }
}
