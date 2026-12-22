package com.eternivity.taskreminder.google;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** The Google event that shows a task, and a hash of what was last sent. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "google_events")
@IdClass(GoogleEvent.Key.class)
public class GoogleEvent {

    public record Key(String userId, UUID taskId) implements Serializable {
        public Key() {
            this(null, null);
        }
    }

    @Id
    @Column(name = "user_id", length = 100)
    private String userId;

    @Id
    @Column(name = "task_id", length = 36)
    private UUID taskId;

    @Column(name = "event_id", nullable = false)
    private String eventId;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
