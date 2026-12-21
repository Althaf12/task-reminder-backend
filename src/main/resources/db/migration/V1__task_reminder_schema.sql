-- Task Reminder, first schema. Database: task_reminder (MariaDB 10.11), managed by Flyway.
-- All DATETIME columns hold UTC (hibernate.jdbc.time_zone). Local times are worked out with
-- user_preferences.time_zone, so a reminder fires at the right moment wherever the server is.

-- Local record of an Eternivity account, created on first visit (same shape as the other apps).
CREATE TABLE users (
    user_id      VARCHAR(100) NOT NULL,
    status       VARCHAR(10)  NOT NULL,
    email        VARCHAR(100) NOT NULL,
    last_seen_at DATETIME     NOT NULL,
    created_at   DATETIME     NOT NULL,
    PRIMARY KEY (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

-- One row per user. time_zone is an IANA name (e.g. Asia/Kolkata) taken from the browser.
CREATE TABLE user_preferences (
    user_id      VARCHAR(100) NOT NULL,
    time_zone    VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    daily_digest BOOLEAN      NOT NULL DEFAULT TRUE,
    digest_time  TIME         NOT NULL DEFAULT '09:00:00',
    updated_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_preferences_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE tasks (
    id           CHAR(36)      NOT NULL,
    user_id      VARCHAR(100)  NOT NULL,
    title        VARCHAR(200)  NOT NULL,
    notes        VARCHAR(2000) NULL,
    priority     VARCHAR(10)   NOT NULL DEFAULT 'MEDIUM',
    status       VARCHAR(10)   NOT NULL DEFAULT 'OPEN',
    due_at       DATETIME(6)   NULL,
    completed_at DATETIME(6)   NULL,
    created_at   DATETIME(6)   NOT NULL,
    updated_at   DATETIME(6)   NOT NULL,
    version      BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_tasks_user_status_due (user_id, status, due_at),
    CONSTRAINT fk_tasks_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

-- A task can have several reminders. Each one fires once: the app shows it from remind_at until
-- the user dismisses it or finishes the task. notified_at is for channels that send once (push, email).
-- user_id is copied from the task so "my due reminders" is one indexed lookup.
CREATE TABLE task_reminders (
    id           CHAR(36)     NOT NULL,
    task_id      CHAR(36)     NOT NULL,
    user_id      VARCHAR(100) NOT NULL,
    remind_at    DATETIME(6)  NOT NULL,
    dismissed_at DATETIME(6)  NULL,
    notified_at  DATETIME(6)  NULL,
    created_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_reminder_task_time (task_id, remind_at),
    KEY idx_reminders_user_due (user_id, dismissed_at, remind_at),
    CONSTRAINT fk_reminders_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

-- The morning email: one row per user per local day. The unique key is what stops a second email
-- on the same day, even after a restart. status: SENDING, SENT, FAILED, EMPTY (nothing open) or NO_EMAIL.
CREATE TABLE email_digests (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     VARCHAR(100) NOT NULL,
    digest_date DATE         NOT NULL,
    status      VARCHAR(10)  NOT NULL,
    task_count  INT          NOT NULL DEFAULT 0,
    attempts    INT          NOT NULL DEFAULT 0,
    updated_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_digest_user_day (user_id, digest_date),
    CONSTRAINT fk_digests_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;
