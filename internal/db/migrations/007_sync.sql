-- Sync with the Android app, which keeps the routines on the phone and works
-- offline (POST /api/sync, internal/routine/sync.go).
--
-- Every change to a user's routines gets a revision: the user's next
-- sync_rev, set by the triggers below, so every writer (the website, MCP,
-- the older API) keeps it without knowing. Taking a revision updates the
-- user's row, which holds that row's lock until the transaction ends, so a
-- user's changes get their revisions in the order they commit: a sync that
-- has seen revision n has seen every change before it.
--
-- Routines and items get a uid the phone can make itself, so one made
-- offline keeps who it is once it reaches the server. changed_at is when a
-- row was last changed (on the phone, for a change it sent): of two changes
-- to the same thing, the later wins.
--
-- What's taken away leaves a row behind for the phone to see: an untick
-- (routine_unchecks), "not today" taken back (routine_days_on) and a deleted
-- routine (deleted_routines). The older tables are unchanged, so the
-- previous release keeps working alongside this one.

ALTER TABLE users ADD COLUMN sync_rev BIGINT NOT NULL DEFAULT 0;

-- The user's next revision; null once the user is gone (an account being deleted).
CREATE FUNCTION sync_bump(who BIGINT) RETURNS BIGINT LANGUAGE sql AS $$
    UPDATE users SET sync_rev = sync_rev + 1 WHERE id = who RETURNING sync_rev
$$;

-- Stamps a row with the user's next revision and, when an update didn't set
-- changed_at itself, the time.
CREATE FUNCTION sync_stamp() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.rev := COALESCE(sync_bump(NEW.user_id), 0);
    IF TG_OP = 'UPDATE' AND NEW.changed_at IS NOT DISTINCT FROM OLD.changed_at THEN
        NEW.changed_at := now();
    END IF;
    RETURN NEW;
END
$$;

-- As sync_stamp, for routine_checks, whose changed_at is checked_at.
CREATE FUNCTION sync_stamp_check() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.rev := COALESCE(sync_bump(NEW.user_id), 0);
    RETURN NEW;
END
$$;

ALTER TABLE routines
    ADD COLUMN uid        UUID NOT NULL DEFAULT gen_random_uuid() UNIQUE,
    ADD COLUMN rev        BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN changed_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX routines_user_rev_idx ON routines (user_id, rev);
CREATE TRIGGER routines_sync BEFORE INSERT OR UPDATE ON routines FOR EACH ROW EXECUTE FUNCTION sync_stamp();

ALTER TABLE routine_items
    ADD COLUMN uid        UUID NOT NULL DEFAULT gen_random_uuid() UNIQUE,
    ADD COLUMN rev        BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN changed_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX routine_items_user_rev_idx ON routine_items (user_id, rev);
CREATE TRIGGER routine_items_sync BEFORE INSERT OR UPDATE ON routine_items FOR EACH ROW EXECUTE FUNCTION sync_stamp();

ALTER TABLE routine_checks ADD COLUMN rev BIGINT NOT NULL DEFAULT 0;
CREATE INDEX routine_checks_user_rev_idx ON routine_checks (user_id, rev);
CREATE TRIGGER routine_checks_sync BEFORE INSERT OR UPDATE ON routine_checks FOR EACH ROW EXECUTE FUNCTION sync_stamp_check();

ALTER TABLE routine_days_off
    ADD COLUMN rev        BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN changed_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX routine_days_off_user_rev_idx ON routine_days_off (user_id, rev);
CREATE TRIGGER routine_days_off_sync BEFORE INSERT OR UPDATE ON routine_days_off FOR EACH ROW EXECUTE FUNCTION sync_stamp();

ALTER TABLE user_settings
    ADD COLUMN rev        BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN changed_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE TRIGGER user_settings_sync BEFORE INSERT OR UPDATE ON user_settings FOR EACH ROW EXECUTE FUNCTION sync_stamp();

-- An item unticked on a day (no routine_checks row then).
CREATE TABLE routine_unchecks (
    item_id    BIGINT NOT NULL REFERENCES routine_items (id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day        DATE NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    rev        BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (item_id, day)
);
CREATE INDEX routine_unchecks_user_rev_idx ON routine_unchecks (user_id, rev);
CREATE TRIGGER routine_unchecks_sync BEFORE INSERT OR UPDATE ON routine_unchecks FOR EACH ROW EXECUTE FUNCTION sync_stamp();

-- "Not today" taken back (no routine_days_off row then).
CREATE TABLE routine_days_on (
    routine_id BIGINT NOT NULL REFERENCES routines (id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day        DATE NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    rev        BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (routine_id, day)
);
CREATE INDEX routine_days_on_user_rev_idx ON routine_days_on (user_id, rev);
CREATE TRIGGER routine_days_on_sync BEFORE INSERT OR UPDATE ON routine_days_on FOR EACH ROW EXECUTE FUNCTION sync_stamp();

-- Routines deleted, so a phone deletes its copy, and a change it sends
-- later to one of them is dropped.
CREATE TABLE deleted_routines (
    uid        UUID PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    rev        BIGINT NOT NULL,
    deleted_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX deleted_routines_user_rev_idx ON deleted_routines (user_id, rev);

-- Not when the routine goes with its user (an account deleted): the user's
-- row is gone by then, so sync_bump is null.
CREATE FUNCTION routines_deleted() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    r BIGINT := sync_bump(OLD.user_id);
BEGIN
    IF r IS NOT NULL THEN
        INSERT INTO deleted_routines (uid, user_id, rev) VALUES (OLD.uid, OLD.user_id, r)
        ON CONFLICT (uid) DO UPDATE SET rev = EXCLUDED.rev;
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER routines_deleted AFTER DELETE ON routines FOR EACH ROW EXECUTE FUNCTION routines_deleted();
