package com.eternivity.taskreminder.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** Local record of an Eternivity account, created on first visit. */
@Data
@NoArgsConstructor
@Entity
@Table(name = "users")
public class User {

    /** status while the account waits to be erased; see AccountService. */
    public static final String CLOSING = "CLOSING";

    @Id
    @Column(name = "user_id", length = 100)
    private String userId;

    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "last_seen_at", nullable = false)
    private LocalDateTime lastSeenAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "email", nullable = false, length = 100)
    private String email;

    /** The name from the sign-in token, shown to the people a list is shared with. */
    @Column(name = "display_name", length = 100)
    private String displayName;

    public boolean closing() {
        return CLOSING.equals(status);
    }
}
