-- Visitors whose events were purged after the retention window, so the all-time unique-visitor
-- count (the README badge) never shrinks. usernames are the accounts the visitor was seen with,
-- so a browser an admin used stays excluded. Only frontend ids are kept, never ip- hashes.
CREATE TABLE archived_visitors (
    visitor_id  VARCHAR(64) PRIMARY KEY,
    usernames   TEXT[]      NOT NULL DEFAULT '{}',
    archived_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
