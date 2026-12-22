package com.eternivity.taskreminder.api;

import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StatsApiTest extends ApiTestBase {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    TaskRepository tasks;

    /** A task finished at noon, daysAgo local days before today. */
    private void doneDaysAgo(String user, int daysAgo, String category) throws Exception {
        Map<String, Object> body = category == null ? Map.of("title", "t") : Map.of("title", "t", "category", category);
        String id = create(user, body);
        call(user, "POST", "/api/v1/tasks/" + id + "/complete", null);
        Task t = tasks.findById(UUID.fromString(id)).orElseThrow();
        t.setCompletedAt(LocalDate.now(IST).minusDays(daysAgo).atTime(LocalTime.NOON).atZone(IST).toInstant());
        tasks.save(t);
    }

    @Test
    void theStreakCountsDaysInARowWithSomethingDone() throws Exception {
        String me = signedUpUser("Asha");
        doneDaysAgo(me, 0, "Home");
        doneDaysAgo(me, 0, "Home");
        doneDaysAgo(me, 1, null);
        doneDaysAgo(me, 2, "Office");
        doneDaysAgo(me, 4, null);
        doneDaysAgo(me, 5, null);
        doneDaysAgo(me, 6, null);
        doneDaysAgo(me, 7, null);

        JsonNode stats = call(me, "GET", "/api/v1/stats", null).body();
        assertThat(stats.get("streak").asInt()).isEqualTo(3);
        assertThat(stats.get("bestStreak").asInt()).isEqualTo(4);
        assertThat(stats.get("doneToday").asInt()).isEqualTo(2);
    }

    @Test
    void aStreakLastsUntilTheEndOfTodayAndNothingDoneMeansNone() throws Exception {
        String me = signedUpUser("Ben");
        assertThat(call(me, "GET", "/api/v1/stats", null).body().get("streak").asInt()).isZero();
        doneDaysAgo(me, 1, null);
        doneDaysAgo(me, 2, null);
        JsonNode stats = call(me, "GET", "/api/v1/stats", null).body();
        assertThat(stats.get("streak").asInt()).isEqualTo(2);
        assertThat(stats.get("doneToday").asInt()).isZero();
    }

    @Test
    void theWeekShowsEachDayAndWhatSlipped() throws Exception {
        String me = signedUpUser("Chen");
        LocalDate today = LocalDate.now(IST);
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        doneDaysAgo(me, 0, "Home");
        doneDaysAgo(me, (int) ChronoUnit.DAYS.between(monday, today) + 1, null); // last Sunday
        String late = create(me, Map.of("title", "File taxes", "dueAt", Instant.now().minus(2, ChronoUnit.DAYS).toString()));
        create(me, Map.of("title", "Later", "dueAt", Instant.now().plus(2, ChronoUnit.DAYS).toString()));

        JsonNode stats = call(me, "GET", "/api/v1/stats", null).body();
        JsonNode week = stats.get("week");
        assertThat(week.get("start").asText()).isEqualTo(monday.toString());
        assertThat(week.get("days")).hasSize(7);
        int index = (int) ChronoUnit.DAYS.between(monday, today);
        assertThat(week.get("days").get(index).get("date").asText()).isEqualTo(today.toString());
        assertThat(week.get("days").get(index).get("done").asInt()).isEqualTo(1);
        assertThat(week.get("done").asInt()).isEqualTo(1);
        assertThat(week.get("lastWeekDone").asInt()).isEqualTo(1);
        assertThat(week.get("categories").get(0).get("category").asText()).isEqualTo("Home");
        assertThat(stats.get("overdue").asInt()).isEqualTo(1);
        assertThat(stats.get("slipped").get(0).get("id").asText()).isEqualTo(late);
    }
}
