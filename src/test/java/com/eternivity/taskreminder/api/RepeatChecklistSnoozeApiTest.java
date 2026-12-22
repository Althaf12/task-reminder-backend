package com.eternivity.taskreminder.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class RepeatChecklistSnoozeApiTest extends ApiTestBase {

    private static List<String> ids(JsonNode tasks) {
        List<String> out = new ArrayList<>();
        tasks.forEach(t -> out.add(t.get("id").asText()));
        return out;
    }

    @Test
    void finishingARepeatingTaskCreatesTheNextOccurrenceOnce() throws Exception {
        String me = signedUpUser("Asha");
        Instant due = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);
        String id = create(me, Map.of("title", "Take medicine", "dueAt", due.toString(),
                "category", "Health", "priority", "HIGH",
                "reminders", List.of(due.minus(15, ChronoUnit.MINUTES).toString()),
                "repeat", Map.of("unit", "DAY", "every", 1),
                "checklist", List.of(Map.of("title", "Morning pill", "done", true), Map.of("title", "Evening pill"))));

        JsonNode created = task(me, id);
        assertThat(created.get("repeat").get("unit").asText()).isEqualTo("DAY");
        assertThat(created.get("repeat").get("every").asInt()).isEqualTo(1);
        assertThat(created.get("checklist")).hasSize(2);

        JsonNode done = call(me, "POST", "/api/v1/tasks/" + id + "/complete", null).body();
        assertThat(done.get("status").asText()).isEqualTo("DONE");
        assertThat(done.get("completedBy").asText()).isEqualTo(me);

        JsonNode open = call(me, "GET", "/api/v1/tasks?status=OPEN", null).body();
        assertThat(open).hasSize(1);
        JsonNode next = open.get(0);
        assertThat(next.get("id").asText()).isNotEqualTo(id);
        assertThat(next.get("title").asText()).isEqualTo("Take medicine");
        assertThat(next.get("category").asText()).isEqualTo("Health");
        assertThat(next.get("priority").asText()).isEqualTo("HIGH");
        assertThat(Instant.parse(next.get("dueAt").asText())).isEqualTo(due.plus(1, ChronoUnit.DAYS));
        assertThat(Instant.parse(next.get("reminders").get(0).get("remindAt").asText()))
                .isEqualTo(due.plus(1, ChronoUnit.DAYS).minus(15, ChronoUnit.MINUTES));
        assertThat(next.get("repeat").get("unit").asText()).isEqualTo("DAY");
        assertThat(next.get("checklist")).hasSize(2);
        assertThat(next.get("checklist").get(0).get("done").asBoolean()).isFalse();

        // Reopening and finishing the first one again does not make a second copy
        call(me, "POST", "/api/v1/tasks/" + id + "/reopen", null);
        call(me, "POST", "/api/v1/tasks/" + id + "/complete", null);
        assertThat(ids(call(me, "GET", "/api/v1/tasks?status=OPEN", null).body())).containsExactly(next.get("id").asText());
    }

    @Test
    void repeatNeedsADueDateAndAValidRule() throws Exception {
        String me = signedUpUser("Ben");
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "repeat", Map.of("unit", "DAY", "every", 1)))
                .status()).isEqualTo(400);
        String due = "2027-01-04T03:30:00Z";
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "dueAt", due,
                "repeat", Map.of("unit", "DAY", "every", 0))).status()).isEqualTo(400);
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "x", "dueAt", due,
                "repeat", Map.of("unit", "FORTNIGHT", "every", 1))).status()).isEqualTo(400);
    }

    @Test
    void weeklyDaysAndTheMonthDayAreKept() throws Exception {
        String me = signedUpUser("Chen");
        String weekly = create(me, Map.of("title", "Gym", "dueAt", "2027-01-04T03:30:00Z",
                "repeat", Map.of("unit", "WEEK", "every", 1, "weekdays", List.of("FRIDAY", "MONDAY"))));
        assertThat(task(me, weekly).get("repeat").get("weekdays").toString()).isEqualTo("[\"MONDAY\",\"FRIDAY\"]");

        // 31 Jan 2027 at 23:00 in Kolkata is still the 31st there, though it is the 31st 17:30 in UTC
        String monthly = create(me, Map.of("title", "Rent", "dueAt", "2027-01-31T17:30:00Z",
                "repeat", Map.of("unit", "MONTH", "every", 1)));
        assertThat(task(me, monthly).get("repeat").get("monthDay").asInt()).isEqualTo(31);
        call(me, "POST", "/api/v1/tasks/" + monthly + "/complete", null);
        JsonNode next = call(me, "GET", "/api/v1/tasks?status=OPEN", null).body();
        JsonNode rent = null;
        for (JsonNode t : next) if (t.get("title").asText().equals("Rent")) rent = t;
        assertThat(rent).isNotNull();
        LocalDate local = LocalDate.ofInstant(Instant.parse(rent.get("dueAt").asText()), ZoneId.of("Asia/Kolkata"));
        assertThat(local).isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    void checklistItemsKeepTheirIdsAndCanBeTickedOneByOne() throws Exception {
        String me = signedUpUser("Dev");
        String id = create(me, Map.of("title", "Pack", "checklist",
                List.of(Map.of("title", " Passport "), Map.of("title", "Charger"))));
        JsonNode items = task(me, id).get("checklist");
        assertThat(items.get(0).get("title").asText()).isEqualTo("Passport");
        String passport = items.get(0).get("id").asText();

        JsonNode ticked = call(me, "POST", "/api/v1/tasks/" + id + "/checklist/" + passport + "/toggle", null).body();
        assertThat(ticked.get("checklist").get(0).get("done").asBoolean()).isTrue();

        // Saving the list again keeps the ids and the ticks, in the new order
        call(me, "PUT", "/api/v1/tasks/" + id, Map.of("title", "Pack", "checklist", List.of(
                Map.of("title", "Socks"),
                Map.of("id", passport, "title", "Passport", "done", true))));
        JsonNode saved = task(me, id).get("checklist");
        assertThat(saved).hasSize(2);
        assertThat(saved.get(0).get("title").asText()).isEqualTo("Socks");
        assertThat(saved.get(1).get("id").asText()).isEqualTo(passport);
        assertThat(saved.get(1).get("done").asBoolean()).isTrue();

        assertThat(call(newUser(), "POST", "/api/v1/tasks/" + id + "/checklist/" + passport + "/toggle", null).status())
                .isEqualTo(404);
        List<Map<String, Object>> tooMany = IntStream.range(0, 51).mapToObj(i -> Map.<String, Object>of("title", "i" + i)).toList();
        assertThat(call(me, "POST", "/api/v1/tasks", Map.of("title", "Big", "checklist", tooMany)).status()).isEqualTo(400);
    }

    @Test
    void snoozeMovesADueReminderLater() throws Exception {
        String me = signedUpUser("Esi");
        String id = create(me, Map.of("title", "Call mum",
                "reminders", List.of(Instant.now().minus(1, ChronoUnit.MINUTES).toString())));
        JsonNode due = call(me, "GET", "/api/v1/reminders/due", null).body();
        assertThat(due).hasSize(1);
        String reminder = due.get(0).get("id").asText();

        Instant until = Instant.now().plus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        Reply snoozed = call(me, "POST", "/api/v1/reminders/" + reminder + "/snooze", Map.of("until", until.toString()));
        assertThat(snoozed.status()).isEqualTo(200);
        assertThat(call(me, "GET", "/api/v1/reminders/due", null).body()).isEmpty();

        JsonNode reminders = task(me, id).get("reminders");
        assertThat(reminders).hasSize(2);
        assertThat(Instant.parse(reminders.get(1).get("remindAt").asText())).isEqualTo(until);
        assertThat(reminders.get(1).get("dismissedAt").isNull()).isTrue();

        assertThat(call(me, "POST", "/api/v1/reminders/" + reminder + "/snooze",
                Map.of("until", Instant.now().minus(1, ChronoUnit.MINUTES).toString())).status()).isEqualTo(400);
        assertThat(call(newUser(), "POST", "/api/v1/reminders/" + reminder + "/snooze",
                Map.of("until", until.toString())).status()).isEqualTo(404);
    }
}
