-- Time zone of the participant's device when the activity was logged, as an
-- IANA zone id ("Europe/Rome", "Asia/Kolkata").
--
-- Why: created_at is stamped by the server in the server's own zone, so a
-- participant abroad saw their "logged at" time hours away from their clock,
-- and the export could not tell when in the participant's day an entry was
-- made. With the zone stored next to the row, created_at can be converted to
-- the participant's local time. start_time / end_time need no conversion (they
-- are already local wall-clock times); the zone says which clock that was.
--
-- Nullable on purpose: rows logged before this migration, and rows coming from
-- app versions that do not send the zone, stay NULL. They are never back-filled
-- with a guess (e.g. the server's zone): a guessed zone would be
-- indistinguishable from a recorded one in the export.
--
-- VARCHAR(64): the longest IANA id today is 32 characters.

ALTER TABLE activity
    ADD COLUMN time_zone VARCHAR(64) NULL;
