-- Real start and end time of an activity, as the participant's local wall-clock
-- time (no time-zone conversion: DATETIME, not TIMESTAMP). When both are set the
-- backend derives duration_mins and activity_date from them.
--
-- Both are nullable on purpose: rows logged before this migration only carry a
-- duration, and their times are left NULL - never back-filled or estimated,
-- because a guessed time would be indistinguishable from a recorded one in the
-- export. Old app versions that still send only a duration keep working too.
--
-- DATETIME is what Hibernate's schema validation (ddl-auto=validate) expects for
-- a LocalDateTime field on MySQL.

ALTER TABLE activity
    ADD COLUMN start_time DATETIME NULL,
    ADD COLUMN end_time   DATETIME NULL;
