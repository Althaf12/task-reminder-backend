package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.UUID;

/** One step of a task. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "task_checklist_items")
public class ChecklistItem {

    @Id
    @Column(name = "id", length = 36)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private Task task;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "done", nullable = false)
    private boolean done;

    @Column(name = "position", nullable = false)
    private int position;

    public ChecklistItem(Task task, String title, boolean done) {
        this.task = task;
        this.title = title;
        this.done = done;
    }

    @PrePersist
    void prePersist() {
        if (id == null) id = UUID.randomUUID();
    }
}
