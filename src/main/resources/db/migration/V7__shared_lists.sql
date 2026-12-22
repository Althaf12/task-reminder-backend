-- Shared lists: a few people see and edit the same tasks, and a task can be given to one of them.
-- Tasks with no list stay private to their creator (tasks.user_id). The owner is also a member row.
-- Invites are links: invite_hash is the SHA-256 of the link's secret, so the database never holds the link.
CREATE TABLE task_lists (
    id                CHAR(36)     NOT NULL,
    name              VARCHAR(60)  NOT NULL,
    owner_id          VARCHAR(100) NOT NULL,
    invite_hash       CHAR(64)     NULL,
    invite_expires_at DATETIME(6)  NULL,
    created_at        DATETIME(6)  NOT NULL,
    updated_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_list_invite (invite_hash),
    CONSTRAINT fk_lists_owner FOREIGN KEY (owner_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE task_list_members (
    list_id   CHAR(36)     NOT NULL,
    user_id   VARCHAR(100) NOT NULL,
    joined_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (list_id, user_id),
    KEY idx_list_members_user (user_id),
    CONSTRAINT fk_members_list FOREIGN KEY (list_id) REFERENCES task_lists (id) ON DELETE CASCADE,
    CONSTRAINT fk_members_user FOREIGN KEY (user_id) REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;

-- assignee_id: the member the task is given to; reminders go to them, otherwise to the creator.
ALTER TABLE tasks
    ADD COLUMN list_id     CHAR(36)     NULL,
    ADD COLUMN assignee_id VARCHAR(100) NULL,
    ADD KEY idx_tasks_list (list_id, status),
    ADD KEY idx_tasks_assignee (assignee_id, status),
    ADD CONSTRAINT fk_tasks_list FOREIGN KEY (list_id) REFERENCES task_lists (id) ON DELETE SET NULL;

-- The name members see, from the sign-in token.
ALTER TABLE users ADD COLUMN display_name VARCHAR(100) NULL;
