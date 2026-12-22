-- The private calendar feed (iCal) link: only its SHA-256 is stored.
ALTER TABLE user_preferences ADD COLUMN feed_token_hash CHAR(64) NULL,
    ADD UNIQUE KEY uq_preferences_feed (feed_token_hash);

-- Google Calendar: the user's consent (refresh token, AES-GCM encrypted with app.token-key) and the
-- calendar Task Reminder made in their account. status: ACTIVE, or BROKEN when Google refused the token.
CREATE TABLE google_connections (
    user_id           VARCHAR(100)  NOT NULL,
    google_email      VARCHAR(200)  NULL,
    refresh_token_enc VARCHAR(1024) NOT NULL,
    calendar_id       VARCHAR(255)  NULL,
    status            VARCHAR(10)   NOT NULL,
    last_sync_at      DATETIME(6)   NULL,
    last_error        VARCHAR(255)  NULL,
    created_at        DATETIME(6)   NOT NULL,
    updated_at        DATETIME(6)   NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_google_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

-- Which Google event shows which task. No foreign key to tasks: when a task is deleted, its row is what
-- says which event to delete. content_hash tells whether the event needs updating.
CREATE TABLE google_events (
    user_id      VARCHAR(100) NOT NULL,
    task_id      CHAR(36)     NOT NULL,
    event_id     VARCHAR(255) NOT NULL,
    content_hash CHAR(64)     NOT NULL,
    updated_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (user_id, task_id),
    CONSTRAINT fk_google_events_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;
