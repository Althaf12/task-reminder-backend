package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;

/** The morning email for one user on one local day. Unique per (user, day). */
@Data
@NoArgsConstructor
@Entity
@Table(name = "email_digests")
public class EmailDigest {

    public enum Status { SENDING, SENT, FAILED, EMPTY, NO_EMAIL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "digest_date", nullable = false)
    private LocalDate digestDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status;

    @Column(name = "task_count", nullable = false)
    private int taskCount;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public EmailDigest(String userId, LocalDate digestDate) {
        this.userId = userId;
        this.digestDate = digestDate;
        this.status = Status.SENDING;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
