-- Reminder emails: a reminder the app has not shown is emailed once it is due. notified_at (from V1)
-- marks a reminder as delivered, by the app or by email; email_attempts caps retries of a failed send.
ALTER TABLE task_reminders
    ADD COLUMN email_attempts INT NOT NULL DEFAULT 0,
    ADD KEY idx_reminders_unsent (notified_at, remind_at);

-- The user can turn reminder emails off on the profile page, apart from the morning email.
ALTER TABLE user_preferences
    ADD COLUMN reminder_email BOOLEAN NOT NULL DEFAULT TRUE;
