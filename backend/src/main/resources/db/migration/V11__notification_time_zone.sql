-- Time zone of the user's device, as an IANA zone id ("Asia/Kolkata"), sent by
-- the client whenever the reminder settings are saved.
--
-- Why: the silent window ("quiet from 22:00 to 08:00") was evaluated on the
-- server's clock (Europe/Rome) for everyone, so a participant abroad who uses
-- the browser was left alone during their day and reminded during their night.
-- The scheduler now reads the window on the participant's own clock: the zone
-- of their latest logged activity (activity.time_zone, V10) when there is one,
-- otherwise this column, otherwise Europe/Rome as before.
--
-- Nullable: rows saved before this migration, and by clients that do not send
-- the zone, keep the previous behaviour.

ALTER TABLE notification_preference
    ADD COLUMN time_zone VARCHAR(64) NULL;
