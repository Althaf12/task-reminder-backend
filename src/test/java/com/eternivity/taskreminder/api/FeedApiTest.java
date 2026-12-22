package com.eternivity.taskreminder.api;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FeedApiTest extends ApiTestBase {

    private static String path(String url) {
        assertThat(url).startsWith("http://api.test/api/v1/feed/").endsWith(".ics");
        return url.substring("http://api.test".length());
    }

    @Test
    void thePrivateFeedListsOpenTasksWithTimes() throws Exception {
        String me = signedUpUser("Asha");
        create(me, Map.of("title", "Pay rent, water; power", "dueAt", "2027-01-01T03:30:00Z",
                "notes", "Landlord\nAccount 42",
                "reminders", List.of("2027-01-01T03:15:00Z"),
                "repeat", Map.of("unit", "MONTH", "every", 1)));
        Instant soon = Instant.now().plus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MINUTES);
        create(me, Map.of("title", "Call back", "reminders", List.of(soon.toString())));
        create(me, Map.of("title", "Someday"));
        String done = create(me, Map.of("title", "Finished", "dueAt", "2027-01-02T03:30:00Z"));
        call(me, "POST", "/api/v1/tasks/" + done + "/complete", null);

        assertThat(call(me, "GET", "/api/v1/integrations", null).body().get("feed").get("active").asBoolean()).isFalse();
        Reply made = call(me, "POST", "/api/v1/feed", null);
        assertThat(made.status()).isEqualTo(200);
        String feed = path(made.body().get("url").asText());
        assertThat(call(me, "GET", "/api/v1/integrations", null).body().get("feed").get("active").asBoolean()).isTrue();

        Reply ics = call(null, "GET", feed, null);
        assertThat(ics.status()).isEqualTo(200);
        assertThat(ics.raw().headers().firstValue("Content-Type").orElse("")).startsWith("text/calendar");
        String body = ics.text().replace("\r\n ", "");
        assertThat(body).startsWith("BEGIN:VCALENDAR\r\n").contains("END:VCALENDAR");
        assertThat(body).contains("SUMMARY:Pay rent\\, water\\; power");
        assertThat(body).contains("DESCRIPTION:Landlord\\nAccount 42");
        assertThat(body).contains("DTSTART;TZID=Asia/Kolkata:20270101T090000");
        assertThat(body).contains("RRULE:FREQ=MONTHLY;BYMONTHDAY=1");
        assertThat(body).contains("TRIGGER:-PT15M");
        assertThat(body).contains("SUMMARY:Call back");
        assertThat(body).doesNotContain("Someday").doesNotContain("Finished");
        for (String line : ics.text().split("\r\n")) assertThat(line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75);
    }

    @Test
    void aNewLinkReplacesTheOldOneAndTheFeedCanBeTurnedOff() throws Exception {
        String me = signedUpUser("Ben");
        String first = path(call(me, "POST", "/api/v1/feed", null).body().get("url").asText());
        String second = path(call(me, "POST", "/api/v1/feed", null).body().get("url").asText());
        assertThat(call(null, "GET", first, null).status()).isEqualTo(404);
        assertThat(call(null, "GET", second, null).status()).isEqualTo(200);
        assertThat(call(me, "DELETE", "/api/v1/feed", null).status()).isEqualTo(204);
        assertThat(call(null, "GET", second, null).status()).isEqualTo(404);
        assertThat(call(null, "GET", "/api/v1/feed/nonsense.ics", null).status()).isEqualTo(404);
    }
}
