package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Data
@NoArgsConstructor
@Entity
@Table(name = "task_list_members")
@IdClass(TaskListMember.Key.class)
public class TaskListMember {

    public record Key(UUID listId, String userId) implements Serializable {
        public Key() {
            this(null, null);
        }
    }

    @Id
    @Column(name = "list_id", length = 36)
    private UUID listId;

    @Id
    @Column(name = "user_id", length = 100)
    private String userId;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    public TaskListMember(UUID listId, String userId) {
        this.listId = listId;
        this.userId = userId;
        this.joinedAt = Instant.now();
    }
}
