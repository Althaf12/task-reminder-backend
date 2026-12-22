package com.eternivity.taskreminder.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SharedListsApiTest extends ApiTestBase {

    private static List<String> titles(JsonNode tasks) {
        List<String> out = new ArrayList<>();
        tasks.forEach(t -> out.add(t.get("title").asText()));
        return out;
    }

    private String newList(String owner, String name) throws Exception {
        Reply r = call(owner, "POST", "/api/v1/lists", Map.of("name", name));
        assertThat(r.status()).isEqualTo(201);
        return r.body().get("id").asText();
    }

    private void join(String owner, String list, String member) throws Exception {
        String token = call(owner, "POST", "/api/v1/lists/" + list + "/invite", null).body().get("token").asText();
        assertThat(call(member, "POST", "/api/v1/lists/join", Map.of("token", token)).status()).isEqualTo(200);
    }

    @Test
    void anInviteLinkLetsSomeoneJoinAndSeeTheListsTasks() throws Exception {
        String asha = signedUpUser("Asha");
        String ben = signedUpUser("Ben");
        String home = newList(asha, "  Home ");

        Reply invite = call(asha, "POST", "/api/v1/lists/" + home + "/invite", null);
        assertThat(invite.status()).isEqualTo(200);
        String token = invite.body().get("token").asText();
        assertThat(token).hasSizeGreaterThan(30);
        assertThat(invite.body().get("expiresAt").isNull()).isFalse();

        JsonNode joined = call(ben, "POST", "/api/v1/lists/join", Map.of("token", token)).body();
        assertThat(joined.get("name").asText()).isEqualTo("Home");
        assertThat(joined.get("role").asText()).isEqualTo("MEMBER");

        JsonNode lists = call(ben, "GET", "/api/v1/lists", null).body();
        assertThat(lists).hasSize(1);
        List<String> names = new ArrayList<>();
        lists.get(0).get("members").forEach(m -> names.add(m.get("name").asText()));
        assertThat(names).containsExactlyInAnyOrder("Asha", "Ben");

        create(asha, Map.of("title", "Buy milk", "listId", home));
        assertThat(titles(call(ben, "GET", "/api/v1/tasks?list=" + home, null).body())).containsExactly("Buy milk");
        // Joining twice is harmless
        assertThat(call(ben, "POST", "/api/v1/lists/join", Map.of("token", token)).status()).isEqualTo(200);
        assertThat(call(ben, "POST", "/api/v1/lists/join", Map.of("token", "wrong")).status()).isEqualTo(404);
    }

    @Test
    void aTaskGivenToAMemberRemindsThemAndShowsOnTheirList() throws Exception {
        String asha = signedUpUser("Asha");
        String ben = signedUpUser("Ben");
        String home = newList(asha, "Home");
        join(asha, home, ben);

        String past = Instant.now().minus(1, ChronoUnit.MINUTES).toString();
        String bins = create(asha, Map.of("title", "Put the bins out", "listId", home, "assigneeId", ben,
                "reminders", List.of(past)));
        create(asha, Map.of("title", "Water plants", "listId", home));
        create(asha, Map.of("title", "My own thing"));

        // Home shows private tasks plus shared ones given to me or to nobody
        assertThat(titles(call(ben, "GET", "/api/v1/tasks?status=OPEN", null).body()))
                .containsExactlyInAnyOrder("Put the bins out", "Water plants");
        assertThat(titles(call(asha, "GET", "/api/v1/tasks?status=OPEN", null).body()))
                .containsExactlyInAnyOrder("Water plants", "My own thing");
        assertThat(titles(call(asha, "GET", "/api/v1/tasks?list=" + home, null).body()))
                .containsExactlyInAnyOrder("Put the bins out", "Water plants");

        // The reminder goes to Ben, not to Asha
        assertThat(call(ben, "GET", "/api/v1/reminders/due", null).body()).hasSize(1);
        assertThat(call(asha, "GET", "/api/v1/reminders/due", null).body()).isEmpty();

        JsonNode done = call(ben, "POST", "/api/v1/tasks/" + bins + "/complete", null).body();
        assertThat(done.get("completedBy").asText()).isEqualTo(ben);
        assertThat(done.get("ownerId").asText()).isEqualTo(asha);
        assertThat(done.get("assigneeId").asText()).isEqualTo(ben);
    }

    @Test
    void outsidersSeeNothingAndOnlyMembersCanBeGivenTasks() throws Exception {
        String asha = signedUpUser("Asha");
        String carl = signedUpUser("Carl");
        String home = newList(asha, "Home");
        String milk = create(asha, Map.of("title", "Buy milk", "listId", home));

        assertThat(call(carl, "GET", "/api/v1/tasks/" + milk, null).status()).isEqualTo(404);
        assertThat(call(carl, "GET", "/api/v1/tasks?list=" + home, null).status()).isEqualTo(404);
        assertThat(call(carl, "POST", "/api/v1/lists/" + home + "/invite", null).status()).isEqualTo(404);
        assertThat(call(carl, "POST", "/api/v1/tasks", Map.of("title", "Sneak in", "listId", home)).status()).isEqualTo(404);
        assertThat(call(asha, "POST", "/api/v1/tasks", Map.of("title", "x", "listId", home, "assigneeId", carl)).status())
                .isEqualTo(400);
        assertThat(call(asha, "POST", "/api/v1/tasks", Map.of("title", "x", "assigneeId", carl)).status()).isEqualTo(400);
    }

    @Test
    void aNewInviteLinkReplacesTheOldOne() throws Exception {
        String asha = signedUpUser("Asha");
        String home = newList(asha, "Home");
        String first = call(asha, "POST", "/api/v1/lists/" + home + "/invite", null).body().get("token").asText();
        call(asha, "POST", "/api/v1/lists/" + home + "/invite", null);
        assertThat(call(signedUpUser("Ben"), "POST", "/api/v1/lists/join", Map.of("token", first)).status()).isEqualTo(404);
        // Turning the link off
        String second = call(asha, "POST", "/api/v1/lists/" + home + "/invite", null).body().get("token").asText();
        assertThat(call(asha, "DELETE", "/api/v1/lists/" + home + "/invite", null).status()).isEqualTo(204);
        assertThat(call(signedUpUser("Cy"), "POST", "/api/v1/lists/join", Map.of("token", second)).status()).isEqualTo(404);
    }

    @Test
    void removingAMemberHandsTheirTasksBack() throws Exception {
        String asha = signedUpUser("Asha");
        String ben = signedUpUser("Ben");
        String home = newList(asha, "Home");
        join(asha, home, ben);
        String bensOwn = create(ben, Map.of("title", "Fix the tap", "listId", home));
        String givenToBen = create(asha, Map.of("title", "Mow the lawn", "listId", home, "assigneeId", ben));

        // Only the owner removes others
        assertThat(call(ben, "DELETE", "/api/v1/lists/" + home + "/members/" + asha, null).status()).isEqualTo(403);
        assertThat(call(asha, "DELETE", "/api/v1/lists/" + home + "/members/" + ben, null).status()).isEqualTo(204);

        assertThat(call(ben, "GET", "/api/v1/tasks/" + bensOwn, null).status()).isEqualTo(404);
        assertThat(call(ben, "GET", "/api/v1/lists", null).body()).isEmpty();
        JsonNode tap = task(asha, bensOwn);
        assertThat(tap.get("ownerId").asText()).isEqualTo(asha);
        assertThat(task(asha, givenToBen).get("assigneeId").isNull()).isTrue();
    }

    @Test
    void aMemberCanLeaveAndTheOwnerCanRenameOrDelete() throws Exception {
        String asha = signedUpUser("Asha");
        String ben = signedUpUser("Ben");
        String home = newList(asha, "Home");
        join(asha, home, ben);
        String ashas = create(asha, Map.of("title", "Plan holiday", "listId", home));
        String bens = create(ben, Map.of("title", "Book tickets", "listId", home));

        assertThat(call(ben, "PUT", "/api/v1/lists/" + home, Map.of("name", "Ours")).status()).isEqualTo(403);
        assertThat(call(asha, "PUT", "/api/v1/lists/" + home, Map.of("name", "Family")).body().get("name").asText())
                .isEqualTo("Family");
        assertThat(call(ben, "DELETE", "/api/v1/lists/" + home, null).status()).isEqualTo(403);
        // The owner cannot leave their own list; they delete it
        assertThat(call(asha, "DELETE", "/api/v1/lists/" + home + "/members/" + asha, null).status()).isEqualTo(400);

        assertThat(call(asha, "DELETE", "/api/v1/lists/" + home, null).status()).isEqualTo(204);
        // Each task goes back to whoever holds it now, as a private task
        assertThat(task(asha, ashas).get("listId").isNull()).isTrue();
        assertThat(call(asha, "GET", "/api/v1/tasks/" + bens, null).status()).isEqualTo(404);
        assertThat(task(ben, bens).get("listId").isNull()).isTrue();
    }

    @Test
    void aSharedTaskWaitsOnlyOnTasksOfTheSameList() throws Exception {
        String asha = signedUpUser("Asha");
        String home = newList(asha, "Home");
        String privateTask = create(asha, Map.of("title", "Private"));
        String shared = create(asha, Map.of("title", "Shared", "listId", home));
        assertThat(call(asha, "POST", "/api/v1/tasks", Map.of("title", "x", "listId", home,
                "dependsOn", List.of(privateTask))).status()).isEqualTo(400);
        create(asha, Map.of("title", "ok", "listId", home, "dependsOn", List.of(shared)));
    }
}
