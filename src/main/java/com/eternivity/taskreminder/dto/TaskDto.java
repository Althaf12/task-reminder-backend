package com.eternivity.taskreminder.dto;

import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TaskDto {

    private TaskDto() {}

    public static final int MAX_REMINDERS = 10;
    public static final int MAX_CATEGORY = 50;
    public static final int MAX_DEPENDENCIES = 20;

    /**
     * Create or replace a task. Times are ISO-8601 instants, e.g. 2026-12-24T09:30:00Z.
     * reminders is the full list: times left out are removed, times kept keep their dismissed state.
     */
    public record TaskRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String notes,
            Task.Priority priority,
            Instant dueAt,
            @Size(max = MAX_REMINDERS) List<@NotNull Instant> reminders,
            @Size(max = MAX_CATEGORY) String category,
            @Size(max = MAX_DEPENDENCIES) List<@NotNull UUID> dependsOn) {}

    /** A task another one waits on. */
    public record DependencyView(UUID id, String title, Task.Status status) {
        public static DependencyView of(Task t) {
            return new DependencyView(t.getId(), t.getTitle(), t.getStatus());
        }
    }

    public record ReminderView(UUID id, Instant remindAt, Instant dismissedAt) {
        public static ReminderView of(TaskReminder r) {
            return new ReminderView(r.getId(), r.getRemindAt(), r.getDismissedAt());
        }
    }

    public record TaskView(
            UUID id,
            String title,
            String notes,
            String category,
            Task.Priority priority,
            Task.Status status,
            Instant dueAt,
            List<ReminderView> reminders,
            List<DependencyView> dependsOn,
            Instant completedAt,
            Instant createdAt,
            Instant updatedAt,
            long version) {

        public static TaskView of(Task t) {
            return new TaskView(t.getId(), t.getTitle(), t.getNotes(), t.getCategory(), t.getPriority(), t.getStatus(), t.getDueAt(),
                    t.getReminders().stream().map(ReminderView::of).toList(),
                    t.getDependsOn().stream().map(DependencyView::of)
                            .sorted(java.util.Comparator.comparing(DependencyView::title, String.CASE_INSENSITIVE_ORDER)).toList(),
                    t.getCompletedAt(), t.getCreatedAt(),
                    t.getUpdatedAt(), t.getVersion());
        }
    }

    /** A reminder that is due now, with its task. */
    public record DueReminder(UUID id, Instant remindAt, TaskView task) {
        public static DueReminder of(TaskReminder r) {
            return new DueReminder(r.getId(), r.getRemindAt(), TaskView.of(r.getTask()));
        }
    }
}
