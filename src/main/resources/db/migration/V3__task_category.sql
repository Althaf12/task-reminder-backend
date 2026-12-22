-- A task's category is the user's own text (Household, Office, anything), so there is no list of
-- categories: each task carries its own, and the user's categories are the distinct values.
ALTER TABLE tasks
    ADD COLUMN category VARCHAR(50) NULL;
