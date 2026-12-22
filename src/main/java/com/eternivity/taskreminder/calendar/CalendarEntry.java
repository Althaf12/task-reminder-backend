package com.eternivity.taskreminder.calendar;

import com.eternivity.taskreminder.model.ChecklistItem;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import com.eternivity.taskreminder.service.Recurrence;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A task as a calendar event, for the calendar feed and Google Calendar alike. The event is at the due time,
 * or, for a task with no due date, at its first reminder. A task with neither is not on the calendar.
 * Reminders before the event become the event's alerts (minutes before), five at most.
 */
public record CalendarEntry(UUID taskId, String title, String description, Instant start, Instant end,
                            String rrule, List<Integer> alertMinutes) {

    public static final Duration LENGTH = Duration.ofMinutes(30);
    static final int MAX_ALERTS = 5;
    /** Google allows alerts up to four weeks ahead. */
    static final int MAX_ALERT_MINUTES = 40320;

    public static CalendarEntry of(Task t, String appUrl) {
        List<TaskReminder> live = t.getReminders().stream().filter(r -> r.getDismissedAt() == null)
                .sorted(Comparator.comparing(TaskReminder::getRemindAt)).toList();
        Instant start = t.getDueAt() != null ? t.getDueAt() : live.isEmpty() ? null : live.get(0).getRemindAt();
        if (start == null) return null;
        List<Integer> alerts = live.stream()
                .filter(r -> !r.getRemindAt().isAfter(start))
                .map(r -> (int) Duration.between(r.getRemindAt(), start).toMinutes())
                .filter(m -> m <= MAX_ALERT_MINUTES)
                .distinct().sorted().limit(MAX_ALERTS).toList();
        Recurrence.Rule rule = t.getDueAt() == null ? null : t.repeatRule();
        return new CalendarEntry(t.getId(), t.getTitle(), description(t, appUrl), start, start.plus(LENGTH),
                rule == null ? null : Recurrence.rrule(rule), alerts);
    }

    private static String description(Task t, String appUrl) {
        StringBuilder s = new StringBuilder();
        if (t.getNotes() != null) s.append(t.getNotes());
        for (ChecklistItem i : t.getChecklist()) {
            if (!s.isEmpty()) s.append('\n');
            s.append(i.isDone() ? "[x] " : "[ ] ").append(i.getTitle());
        }
        if (t.getCategory() != null) {
            if (!s.isEmpty()) s.append('\n');
            s.append("Category: ").append(t.getCategory());
        }
        if (appUrl != null && !appUrl.isBlank()) {
            if (!s.isEmpty()) s.append("\n\n");
            s.append("Open Task Reminder: ").append(appUrl);
        }
        return s.toString();
    }
}
