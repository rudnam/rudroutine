-- History per habit (an item, followed across routines), and changes that
-- keep the past as it was: a routine deleted is archived with its days, a
-- change to a routine's days of the week applies from that day on, and an
-- item moved to another routine is a new item that follows the old one.
--
-- The previous release keeps working alongside this one: it doesn't read
-- the new columns, and an archived routine is one it no longer lists.

-- When the routine was deleted. It leaves Today and Routines; its items'
-- days stay in History.
ALTER TABLE routines ADD COLUMN archived_at TIMESTAMPTZ;

-- The item this one carries on from (moved from another routine): the two
-- are one habit in History.
ALTER TABLE routine_items ADD COLUMN follows_uid UUID;

-- A routine's days of the week before a change: on days before day, it was
-- on weekdays (a mask, as routines.weekdays); from day on, the next change's
-- mask, or the routine's own. Written by the trigger below, so every writer
-- (the website, MCP, a phone's sync) keeps it without knowing.
CREATE TABLE routine_weekday_changes (
    routine_id BIGINT NOT NULL REFERENCES routines (id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day        DATE NOT NULL,
    weekdays   SMALLINT NOT NULL CHECK (weekdays BETWEEN 1 AND 127),
    rev        BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (routine_id, day)
);
CREATE INDEX routine_weekday_changes_user_rev_idx ON routine_weekday_changes (user_id, rev);
CREATE TRIGGER routine_weekday_changes_sync BEFORE INSERT OR UPDATE ON routine_weekday_changes
    FOR EACH ROW EXECUTE FUNCTION sync_stamp_check();

-- The user's day (see day_starts_at) that a time falls in.
CREATE FUNCTION user_day(who BIGINT, t TIMESTAMPTZ) RETURNS DATE LANGUAGE plpgsql STABLE AS $$
DECLARE
    zone  TEXT;
    start INTEGER;
BEGIN
    SELECT time_zone, day_starts_at INTO zone, start FROM user_settings WHERE user_id = who;
    IF NOT FOUND THEN
        RETURN (t AT TIME ZONE 'UTC')::date;
    END IF;
    BEGIN
        RETURN ((t AT TIME ZONE zone) - make_interval(mins => start))::date;
    EXCEPTION WHEN OTHERS THEN -- a zone PostgreSQL doesn't know
        RETURN ((t AT TIME ZONE 'UTC') - make_interval(mins => start))::date;
    END;
END
$$;

-- Runs after routines_sync (triggers run in name order), so changed_at is set.
-- Of several changes on one day, the first keeps what it was before them.
CREATE FUNCTION routines_weekdays_changed() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.weekdays IS DISTINCT FROM OLD.weekdays THEN
        INSERT INTO routine_weekday_changes (routine_id, user_id, day, weekdays)
        VALUES (OLD.id, OLD.user_id, user_day(OLD.user_id, NEW.changed_at), OLD.weekdays)
        ON CONFLICT (routine_id, day) DO NOTHING;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER routines_weekdays BEFORE UPDATE ON routines FOR EACH ROW EXECUTE FUNCTION routines_weekdays_changed();
