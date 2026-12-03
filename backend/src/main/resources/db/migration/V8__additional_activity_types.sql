-- Categories requested after the participant test (December 2026): activities
-- that did not fit the original seven were being filed under Leisure (sleep in
-- particular), inflating it. Idempotent like V2: a row is inserted only if no
-- type with that name exists yet.
--
-- The is_instrumental / is_routinary flags below are provisional defaults,
-- pending confirmation from the research team; they can be corrected later with
-- a plain UPDATE migration without touching the logged activities.

INSERT INTO activity_type (name, description, is_instrumental, is_routinary, created_at, updated_at)
SELECT * FROM (
    SELECT 'Sleep/Rest'       AS name, 'Sleeping, naps and rest'              AS description, 1 AS is_instrumental, 1 AS is_routinary, NOW() AS created_at, NOW() AS updated_at UNION ALL
    SELECT 'Shopping',                 'Groceries and other purchases',                 1, 0, NOW(), NOW() UNION ALL
    SELECT 'Household/Chores',         'Cleaning, laundry and household tasks',         1, 1, NOW(), NOW() UNION ALL
    SELECT 'Other',                    'Anything that fits no other category',          0, 0, NOW(), NOW()
) AS seed
WHERE NOT EXISTS (
    SELECT 1 FROM activity_type at WHERE at.name = seed.name
);
