-- The activity form has always collected a free-text name, optional details and
-- a per-activity recurrence (Routinary / Exceptional), but the table had no
-- column for any of them, so the backend silently discarded all three.
-- Rows logged before this migration keep NULL: the values were never stored and
-- cannot be reconstructed.
--
-- `recurrence` is VARCHAR(1) rather than CHAR(1) so that Hibernate's schema
-- validation (ddl-auto=validate) matches the String mapping.

ALTER TABLE activity
    ADD COLUMN name       VARCHAR(150) NULL,
    ADD COLUMN details    VARCHAR(500) NULL,
    ADD COLUMN recurrence VARCHAR(1)   NULL;
