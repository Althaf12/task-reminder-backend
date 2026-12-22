package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** A list shared by a few people. Its owner is also one of its members. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "task_lists")
public class TaskList {

    @Id
    @Column(name = "id", length = 36)
    private UUID id;

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    @Column(name = "owner_id", nullable = false, length = 100)
    private String ownerId;

    /** SHA-256 (hex) of the invite link's secret, or null when there is no link. */
    @Column(name = "invite_hash", length = 64)
    private String inviteHash;

    @Column(name = "invite_expires_at")
    private Instant inviteExpiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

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
