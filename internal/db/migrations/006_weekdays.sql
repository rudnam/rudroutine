-- The days of the week a routine is on (Routines › a routine › Days). A
-- mask: bit 0 is Monday, bit 6 Sunday. Every day by default, as before.
ALTER TABLE routines ADD COLUMN weekdays SMALLINT NOT NULL DEFAULT 127
    CHECK (weekdays BETWEEN 1 AND 127);
