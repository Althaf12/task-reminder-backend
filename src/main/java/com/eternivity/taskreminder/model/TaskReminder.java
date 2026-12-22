package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.Instant;
import java.util.UUID;

/** One moment to remind the user of a task. Shown from remindAt until dismissed or the task is done. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "task_reminders")
public class TaskReminder {

    @Id
    @Column(name = "id", length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Task task;

    /** Who is reminded: the task's responsible user, kept in step by TaskService. */
    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "remind_at", nullable = false)
    private Instant remindAt;

    @Column(name = "dismissed_at")
    private Instant dismissedAt;

    /** When the reminder reached the user: shown by the open app, or sent by email. Null until then. */
    @Column(name = "notified_at")
    private Instant notifiedAt;

    /** How many times sending the reminder email was tried. */
    @Column(name = "email_attempts", nullable = false)
    private int emailAttempts;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public TaskReminder(Task task, Instant remindAt) {
        this.task = task;
        this.userId = task.responsibleUserId();
        this.remindAt = remindAt;
    }

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = Instant.now();
    }
}
