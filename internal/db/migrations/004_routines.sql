-- Routines (internal/routine): ordered checklists, such as a morning and an
-- evening routine, ticked once a day.

-- Each user's settings. The row is made the first time they use the app,
-- together with their starting routines; that it exists means "set up", so
-- deleting every routine doesn't bring the defaults back.
CREATE TABLE user_settings (
    user_id       BIGINT PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    -- IANA name, e.g. Asia/Tokyo. "Today" is today in this zone.
    time_zone     TEXT NOT NULL DEFAULT 'UTC',
    -- Minutes after midnight when a new day starts (240 = 04:00), so an
    -- evening routine done at 00:30 still counts for the evening before.
    day_starts_at INTEGER NOT NULL DEFAULT 240 CHECK (day_starts_at BETWEEN 0 AND 720),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE routines (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name       TEXT NOT NULL,
    -- Minutes after midnight from which this is the routine the app opens to.
    starts_at  INTEGER NOT NULL CHECK (starts_at BETWEEN 0 AND 1439),
    -- Minutes after midnight for the phone's one reminder, if the routine
    -- isn't done by then. NULL: no reminder.
    nudge_at   INTEGER CHECK (nudge_at BETWEEN 0 AND 1439),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX routines_user_id_idx ON routines (user_id);

-- Items are archived rather than deleted, so past days keep their totals.
CREATE TABLE routine_items (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    routine_id  BIGINT NOT NULL REFERENCES routines (id) ON DELETE CASCADE,
    user_id     BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name        TEXT NOT NULL,
    position    INTEGER NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    archived_at TIMESTAMPTZ
);
CREATE INDEX routine_items_routine_id_idx ON routine_items (routine_id, position);

-- An item ticked on a day (the user's day, see day_starts_at).
CREATE TABLE routine_checks (
    item_id    BIGINT NOT NULL REFERENCES routine_items (id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day        DATE NOT NULL,
    checked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (item_id, day)
);
CREATE INDEX routine_checks_user_day_idx ON routine_checks (user_id, day);

-- "Not today": a routine set aside for a day (travelling, ill). Such days
-- don't count in history and get no reminder.
CREATE TABLE routine_days_off (
    routine_id BIGINT NOT NULL REFERENCES routines (id) ON DELETE CASCADE,
    user_id    BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    day        DATE NOT NULL,
    PRIMARY KEY (routine_id, day)
);
CREATE INDEX routine_days_off_user_day_idx ON routine_days_off (user_id, day);
