package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import com.eternivity.taskreminder.service.Recurrence;
import org.hibernate.annotations.BatchSize;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.stream.Collectors;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
@NoArgsConstructor
@Entity
@Table(name = "tasks")
public class Task {

    public enum Priority { LOW, MEDIUM, HIGH }

    public enum Status { OPEN, DONE }

    @Id
    @Column(name = "id", length = 36)
    private UUID id;

    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "notes", length = 2000)
    private String notes;

    /** The user's own grouping (Household, Office, ...), or null. */
    @Column(name = "category", length = 50)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private Priority priority = Priority.MEDIUM;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status = Status.OPEN;

    @Column(name = "due_at")
    private Instant dueAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    /** Who ticked it: the creator, or another member of its list. */
    @Column(name = "completed_by", length = 100)
    private String completedBy;

    /** The shared list it is on, or null for a private task of userId. */
    @Column(name = "list_id", length = 36)
    private UUID listId;

    /** The list member it is given to, or null. */
    @Column(name = "assignee_id", length = 100)
    private String assigneeId;

    /** Repeat rule; see {@link Recurrence}. Null unit means it does not repeat. */
    @Enumerated(EnumType.STRING)
    @Column(name = "repeat_unit", length = 5)
    private Recurrence.Unit repeatUnit;

    @Column(name = "repeat_every")
    private Integer repeatEvery;

    /** WEEK only: day names, comma separated. */
    @Column(name = "repeat_weekdays", length = 27)
    private String repeatWeekdays;

    @Column(name = "repeat_month_day")
    private Integer repeatMonthDay;

    /** On a finished occurrence: the occurrence created after it. */
    @Column(name = "repeat_next_id", length = 36)
    private UUID repeatNextId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** Loaded in batches, so a list of tasks costs one extra query, not one per task. */
    @OneToMany(mappedBy = "task", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("remindAt ASC")
    @BatchSize(size = 100)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<TaskReminder> reminders = new ArrayList<>();

    /** Tasks this one waits on. A list, not a set: a task's hash changes as it is edited. */
    @ManyToMany
    @JoinTable(name = "task_dependencies",
            joinColumns = @JoinColumn(name = "task_id"),
            inverseJoinColumns = @JoinColumn(name = "depends_on_id"))
    @BatchSize(size = 100)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<Task> dependsOn = new ArrayList<>();

    @OneToMany(mappedBy = "task", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC")
    @BatchSize(size = 100)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private List<ChecklistItem> checklist = new ArrayList<>();

    /** Who is reminded of it: the member it is given to, otherwise its creator. */
    public String responsibleUserId() {
        return assigneeId != null ? assigneeId : userId;
    }

    public Recurrence.Rule repeatRule() {
        if (repeatUnit == null) return null;
        EnumSet<DayOfWeek> days = repeatWeekdays == null || repeatWeekdays.isBlank() ? null
                : Arrays.stream(repeatWeekdays.split(",")).map(DayOfWeek::valueOf)
                        .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
        return new Recurrence.Rule(repeatUnit, repeatEvery == null ? 1 : repeatEvery, days, repeatMonthDay);
    }

    public void setRepeatRule(Recurrence.Rule rule) {
        repeatUnit = rule == null ? null : rule.unit();
        repeatEvery = rule == null ? null : rule.every();
        repeatWeekdays = rule == null || rule.weekdays() == null ? null
                : rule.weekdays().stream().sorted().map(DayOfWeek::name).collect(Collectors.joining(","));
        repeatMonthDay = rule == null ? null : rule.monthDay();
    }

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
        createdAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }
}
