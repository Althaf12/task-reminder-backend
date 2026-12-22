-- Repeating tasks, checklists, and who finished a task (for streaks).
-- A repeating task is one row per occurrence: finishing it creates the next row, so the done list and the
-- weekly review keep every occurrence. repeat_next_id points from a finished occurrence to the next one, so
-- reopening and finishing it again does not create a second copy.
ALTER TABLE tasks
    ADD COLUMN repeat_unit      VARCHAR(5)   NULL COMMENT 'DAY, WEEK, MONTH or YEAR; null = does not repeat',
    ADD COLUMN repeat_every     INT          NULL,
    ADD COLUMN repeat_weekdays  VARCHAR(27)  NULL COMMENT 'WEEK only: MONDAY,FRIDAY style list',
    ADD COLUMN repeat_month_day TINYINT      NULL COMMENT 'MONTH only: 1-31, a short month uses its last day',
    ADD COLUMN repeat_next_id   CHAR(36)     NULL,
    ADD COLUMN completed_by     VARCHAR(100) NULL,
    ADD KEY idx_tasks_completed_by (completed_by, completed_at);

UPDATE tasks SET completed_by = user_id WHERE status = 'DONE';

-- The steps of a task, in order.
CREATE TABLE task_checklist_items (
    id       CHAR(36)     NOT NULL,
    task_id  CHAR(36)     NOT NULL,
    title    VARCHAR(200) NOT NULL,
    done     BOOLEAN      NOT NULL DEFAULT FALSE,
    position INT          NOT NULL,
    PRIMARY KEY (id),
    KEY idx_checklist_task (task_id, position),
    CONSTRAINT fk_checklist_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;
