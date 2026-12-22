package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalTime;

@Data
@NoArgsConstructor
@Entity
@Table(name = "user_preferences")
public class UserPreferences {

    public static final String DEFAULT_ZONE = "Asia/Kolkata";
    public static final String DEFAULT_FONT_SIZE = "S";

    @Id
    @Column(name = "user_id", length = 100)
    private String userId;

    /** IANA zone name, such as Asia/Kolkata. */
    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone = DEFAULT_ZONE;

    @Column(name = "daily_digest", nullable = false)
    private boolean dailyDigest = true;

    @Column(name = "digest_time", nullable = false)
    private LocalTime digestTime = LocalTime.of(9, 0);

    /** Email a reminder the app has not shown, at its time. */
    @Column(name = "reminder_email", nullable = false)
    private boolean reminderEmail = true;

    /** S, M or L: the text size chosen on the profile page. */
    @Column(name = "font_size", nullable = false, length = 1)
    private String fontSize = DEFAULT_FONT_SIZE;

    /** SHA-256 of the calendar feed link's secret, or null when there is no feed. */
    @Column(name = "feed_token_hash", length = 64)
    private String feedTokenHash;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public UserPreferences(String userId) {
        this.userId = userId;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
