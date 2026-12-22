package com.eternivity.taskreminder.digest;

import com.eternivity.taskreminder.model.Task;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The morning email's layout, without a database or a mail server. */
class DigestEmailTest {

    private static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static Task task(String title, String category, String dueUtc) {
        Task t = new Task();
        t.setTitle(title);
        t.setCategory(category);
        t.setDueAt(dueUtc == null ? null : Instant.parse(dueUtc));
        return t;
    }

    @Test
    void withCategoriesTasksAreGroupedByCategoryWithUncategorisedLast() {
        List<Task> open = List.of(
                task("Send report", "Office", "2026-12-23T06:00:00Z"),     // yesterday: overdue
                task("Fix tap", "household", "2026-12-24T08:00:00Z"),      // today
                task("Call mum", null, null),
                task("Book room", "Office", "2026-12-26T06:00:00Z"));
        DigestEmail mail = new DigestEmail(open, TODAY, KOLKATA, "https://tasks.test");

        String text = mail.text();
        assertThat(text.indexOf("household (1)")).isPositive()
                .isLessThan(text.indexOf("Office (2)"));
        assertThat(text.indexOf("Office (2)")).isLessThan(text.indexOf("No category (1)"));
        assertThat(text).contains("- Send report (overdue, Yesterday 11:30 AM)");
        assertThat(text).doesNotContain("Due today (");

        String html = mail.html();
        assertThat(html).contains(">Office · 2</h2>").contains(">No category · 1</h2>");
        assertThat(mail.subject()).startsWith("4 open tasks (1 overdue, 1 due today)");
    }

    @Test
    void withoutCategoriesTheEmailKeepsItsSectionsByDay() {
        List<Task> open = List.of(task("Send report", null, "2026-12-23T06:00:00Z"), task("Call mum", null, null));
        String text = new DigestEmail(open, TODAY, KOLKATA, "https://tasks.test").text();
        assertThat(text).contains("Overdue (1)").contains("No due date (1)").doesNotContain("No category");
    }
}
