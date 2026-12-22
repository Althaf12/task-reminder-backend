package com.eternivity.taskreminder.dto;

import com.eternivity.taskreminder.model.ChecklistItem;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import com.eternivity.taskreminder.service.Recurrence;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class TaskDto {

    private TaskDto() {}

    public static final int MAX_REMINDERS = 10;
    public static final int MAX_CATEGORY = 50;
    public static final int MAX_DEPENDENCIES = 20;
    public static final int MAX_CHECKLIST = 50;

    /**
     * How a task repeats. every: 1 = every day/week/month/year, 2 = every other one.
     * weekdays (WEEK only) default to the due date's weekday; monthDay (MONTH only) to the due date's day.
     */
    public record Repeat(@NotNull Recurrence.Unit unit,
                         @NotNull @Min(1) @Max(Recurrence.MAX_EVERY) Integer every,
                         @Size(max = 7) List<@NotNull DayOfWeek> weekdays,
                         @Min(1) @Max(31) Integer monthDay) {

        public static Repeat of(Recurrence.Rule rule) {
            if (rule == null) return null;
            return new Repeat(rule.unit(), rule.every(),
                    rule.weekdays() == null ? null : rule.weekdays().stream().sorted().toList(), rule.monthDay());
        }
    }

    /** A checklist step. id is left out for a new step; a step sent back with its id keeps it. */
    public record ChecklistItemRequest(UUID id, @NotBlank @Size(max = 200) String title, boolean done) {}

    public record ChecklistItemView(UUID id, String title, boolean done) {
        public static ChecklistItemView of(ChecklistItem i) {
            return new ChecklistItemView(i.getId(), i.getTitle(), i.isDone());
        }
    }

    /**
     * Create or replace a task. Times are ISO-8601 instants, e.g. 2026-12-24T09:30:00Z.
     * reminders, checklist and dependsOn are full lists: what is left out is removed.
     * listId puts the task on a shared list; assigneeId gives it to a member of that list.
     */
    public record TaskRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String notes,
            Task.Priority priority,
            Instant dueAt,
            @Size(max = MAX_REMINDERS) List<@NotNull Instant> reminders,
            @Size(max = MAX_CATEGORY) String category,
            @Size(max = MAX_DEPENDENCIES) List<@NotNull UUID> dependsOn,
            @Valid Repeat repeat,
            @Size(max = MAX_CHECKLIST) List<@Valid @NotNull ChecklistItemRequest> checklist,
            UUID listId,
            @Size(max = 100) String assigneeId) {}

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

    /** ownerId is the creator; completedBy who ticked it. */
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
            Repeat repeat,
            List<ChecklistItemView> checklist,
            UUID listId,
            String ownerId,
            String assigneeId,
            Instant completedAt,
            String completedBy,
            Instant createdAt,
            Instant updatedAt,
            long version) {

        public static TaskView of(Task t) {
            return new TaskView(t.getId(), t.getTitle(), t.getNotes(), t.getCategory(), t.getPriority(), t.getStatus(),
                    t.getDueAt(),
                    t.getReminders().stream().map(ReminderView::of).toList(),
                    t.getDependsOn().stream().map(DependencyView::of)
                            .sorted(Comparator.comparing(DependencyView::title, String.CASE_INSENSITIVE_ORDER)).toList(),
                    Repeat.of(t.repeatRule()),
                    t.getChecklist().stream().map(ChecklistItemView::of).toList(),
                    t.getListId(), t.getUserId(), t.getAssigneeId(),
                    t.getCompletedAt(), t.getCompletedBy(), t.getCreatedAt(), t.getUpdatedAt(), t.getVersion());
        }
    }

    /** A reminder that is due now, with its task. */
    public record DueReminder(UUID id, Instant remindAt, TaskView task) {
        public static DueReminder of(TaskReminder r) {
            return new DueReminder(r.getId(), r.getRemindAt(), TaskView.of(r.getTask()));
        }
    }

    /** Snooze a due reminder: it is dismissed and a new one is set for until. */
    public record SnoozeRequest(@NotNull Instant until) {}
}
