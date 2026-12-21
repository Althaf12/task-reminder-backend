-- Task Reminder, first schema. Database: task_reminder (MariaDB 10.11), managed by Flyway.

-- Local record of an Eternivity account, created on first visit (same shape as the other apps).
CREATE TABLE users (
    user_id      VARCHAR(100) NOT NULL,
    status       VARCHAR(10)  NOT NULL,
    email        VARCHAR(100) NOT NULL,
    last_seen_at DATETIME     NOT NULL,
    created_at   DATETIME     NOT NULL,
    PRIMARY KEY (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

-- Times are UTC (hibernate.jdbc.time_zone). due_at and remind_at are optional.
CREATE TABLE tasks (
    id                    CHAR(36)      NOT NULL,
    user_id               VARCHAR(100)  NOT NULL,
    title                 VARCHAR(200)  NOT NULL,
    notes                 VARCHAR(2000) NULL,
    priority              VARCHAR(10)   NOT NULL DEFAULT 'MEDIUM',
    status                VARCHAR(10)   NOT NULL DEFAULT 'OPEN',
    due_at                DATETIME(6)   NULL,
    remind_at             DATETIME(6)   NULL,
    reminder_dismissed_at DATETIME(6)   NULL,
    completed_at          DATETIME(6)   NULL,
    created_at            DATETIME(6)   NOT NULL,
    updated_at            DATETIME(6)   NOT NULL,
    version               BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_tasks_user_status (user_id, status),
    KEY idx_tasks_user_remind (user_id, remind_at),
    CONSTRAINT fk_tasks_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;
