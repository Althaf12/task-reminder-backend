-- A task can wait on other tasks of the same user ("paint the room" waits on "buy paint").
-- One row per link; deleting either task removes it.
CREATE TABLE task_dependencies (
    task_id       CHAR(36) NOT NULL,
    depends_on_id CHAR(36) NOT NULL,
    PRIMARY KEY (task_id, depends_on_id),
    KEY idx_dependencies_depends_on (depends_on_id),
    CONSTRAINT fk_dependencies_task FOREIGN KEY (task_id) REFERENCES tasks (id) ON DELETE CASCADE,
    CONSTRAINT fk_dependencies_depends_on FOREIGN KEY (depends_on_id) REFERENCES tasks (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci;
