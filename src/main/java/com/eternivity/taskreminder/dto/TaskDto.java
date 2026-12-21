package com.eternivity.taskreminder.dto;

import com.eternivity.taskreminder.model.Task;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class TaskDto {

    private TaskDto() {}

    /** Create or replace a task. Times are ISO-8601 instants, e.g. 2026-12-24T09:30:00Z. */
    public record TaskRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String notes,
            Task.Priority priority,
            Instant dueAt,
            Instant remindAt) {}

    public record TaskView(
            UUID id,
            String title,
            String notes,
            Task.Priority priority,
            Task.Status status,
            Instant dueAt,
            Instant remindAt,
            Instant reminderDismissedAt,
            Instant completedAt,
            Instant createdAt,
            Instant updatedAt,
            long version) {

        public static TaskView of(Task t) {
            return new TaskView(t.getId(), t.getTitle(), t.getNotes(), t.getPriority(), t.getStatus(), t.getDueAt(),
                    t.getRemindAt(), t.getReminderDismissedAt(), t.getCompletedAt(), t.getCreatedAt(), t.getUpdatedAt(),
                    t.getVersion());
        }
    }
}
