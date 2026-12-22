package com.eternivity.taskreminder.google;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** A user's consent for Task Reminder to keep its own calendar in their Google account. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "google_connections")
public class GoogleConnection {

    public enum Status { ACTIVE, BROKEN }

    @Id
    @Column(name = "user_id", length = 100)
    private String userId;

    @Column(name = "google_email", length = 200)
    private String googleEmail;

    /** AES-GCM encrypted with app.token-key (TokenCipher). */
    @Column(name = "refresh_token_enc", nullable = false, length = 1024)
    private String refreshTokenEnc;

    @Column(name = "calendar_id")
    private String calendarId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status = Status.ACTIVE;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        createdAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }
}
