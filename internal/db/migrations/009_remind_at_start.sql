-- A routine's reminder is at its start: nudge_at follows starts_at, and is
-- still null for no reminder. The update stamps each row (routines_sync), so
-- phones sync the new time.
UPDATE routines SET nudge_at = starts_at WHERE nudge_at IS NOT NULL AND nudge_at <> starts_at;
