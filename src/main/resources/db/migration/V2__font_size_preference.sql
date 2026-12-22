-- Text size chosen on the profile page: S (small, the default), M (medium) or L (large),
-- the same choice and codes as Expense Tracker.
ALTER TABLE user_preferences
    ADD COLUMN font_size CHAR(1) NOT NULL DEFAULT 'S';
