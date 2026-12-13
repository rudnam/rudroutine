package routine

import (
	"context"
	"database/sql"
	"errors"
	"net/http"
	"time"

	"github.com/rudnam/rudroutine/internal/account"
	"github.com/rudnam/rudroutine/internal/httpx"
)

// Sync is how the Android app keeps its copy of the routines, which it
// works from offline, in step with the server: it sends what it changed
// since it last synced and gets back what changed here since then (by the
// website, Claude or another phone). Every change has a revision
// (migrations/007_sync.sql); the app keeps the last one it saw.
//
// Routines and items are named by uid, which the phone makes for the ones
// it creates. Of two changes to the same thing, the later (changed_at)
// wins, and a deleted routine stays deleted. A change that can't apply (its
// routine or item is gone, or it isn't valid) is dropped: what's true here
// comes back with the answer.

// SyncChanges are changes in either direction. In an answer, a routine,
// item or setting is all of it, as it is now.
type SyncChanges struct {
	Routines []SyncRoutine `json:"routines"`
	Items    []SyncItem    `json:"items"`
	Checks   []SyncCheck   `json:"checks"`
	DaysOff  []SyncDayOff  `json:"days_off"`
	// DeletedRoutines are uids of routines deleted, with their items and
	// days. From a phone, such a routine is archived here; to a phone that
	// doesn't keep archived routines (SyncRequest.KeepsArchived), an
	// archived routine is one deleted.
	DeletedRoutines []string      `json:"deleted_routines"`
	Settings        *SyncSettings `json:"settings,omitempty"`
	// WeekdayChanges are routines' days of the week before a change (only in
	// answers, and only to a phone that keeps archived routines).
	WeekdayChanges []SyncWeekdayChange `json:"weekday_changes,omitempty"`
}

// SyncWeekdayChange: on days before Day, the routine was on Weekdays.
type SyncWeekdayChange struct {
	RoutineUID string `json:"routine_uid"`
	Day        string `json:"day"`
	Weekdays   []int  `json:"weekdays"`
}

type SyncRoutine struct {
	UID       string    `json:"uid"`
	Name      string    `json:"name"`
	StartsAt  string    `json:"starts_at"`
	NudgeAt   *string   `json:"nudge_at"`
	Weekdays  []int     `json:"weekdays"`
	CreatedAt time.Time `json:"created_at"`
	ChangedAt time.Time `json:"changed_at"`
	// ArchivedAt is when it was deleted (only to a phone that keeps archived
	// routines): it's gone from the day, and its days stay in History.
	ArchivedAt *time.Time `json:"archived_at,omitempty"`
}

// SyncItem is an item; ArchivedAt is when it was taken out of its routine
// (it stays in past days). Taking an item out can't be undone.
type SyncItem struct {
	UID        string     `json:"uid"`
	RoutineUID string     `json:"routine_uid"`
	Name       string     `json:"name"`
	Position   int        `json:"position"`
	CreatedAt  time.Time  `json:"created_at"`
	ArchivedAt *time.Time `json:"archived_at"`
	ChangedAt  time.Time  `json:"changed_at"`
	// FollowsUID is the item this one carries on from, moved from another
	// routine: one habit in History. Only set when the item is made.
	FollowsUID *string `json:"follows_uid,omitempty"`
}

type SyncCheck struct {
	ItemUID   string    `json:"item_uid"`
	Day       string    `json:"day"`
	Done      bool      `json:"done"`
	ChangedAt time.Time `json:"changed_at"`
}

type SyncDayOff struct {
	RoutineUID string    `json:"routine_uid"`
	Day        string    `json:"day"`
	Off        bool      `json:"off"`
	ChangedAt  time.Time `json:"changed_at"`
}

type SyncSettings struct {
	TimeZone    string `json:"time_zone"`
	DayStartsAt string `json:"day_starts_at"`
	// Since is the day the user started (YYYY-MM-DD); only in answers.
	Since     string    `json:"since,omitempty"`
	ChangedAt time.Time `json:"changed_at"`
}

// SyncRequest is what the phone sends: Since is the revision it last got,
// or null for everything (the first sync).
type SyncRequest struct {
	Since   *int64      `json:"since"`
	Changes SyncChanges `json:"changes"`
	// KeepsArchived says the phone keeps archived routines (and History by
	// habit): it gets them with archived_at, rather than as deleted.
	KeepsArchived bool `json:"keeps_archived"`
}

// SyncResponse is what changed after Since (everything, when Full), up to Rev.
type SyncResponse struct {
	Rev     int64       `json:"rev"`
	Full    bool        `json:"full"`
	Changes SyncChanges `json:"changes"`
}

// maxSyncBody is larger than other requests: a phone offline for weeks sends every tick.
const maxSyncBody = 4 << 20

func (h *Handler) sync(w http.ResponseWriter, r *http.Request) error {
	var in SyncRequest
	if err := httpx.ReadJSON(w, r, maxSyncBody, &in); err != nil {
		return err
	}
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	userID := account.UserFrom(r).ID
	if err := h.store.ApplySync(r.Context(), userID, st, in.Changes, h.now()); err != nil {
		return err
	}
	if st, err = h.store.readSettings(r.Context(), userID); err != nil {
		return err
	}
	out, err := h.store.SyncSince(r.Context(), userID, st, in.Since, in.KeepsArchived)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, out)
	return nil
}

// ApplySync applies a phone's changes, in one transaction. now caps the
// times it sends, so a phone whose clock is ahead can't win every change
// after it.
func (s *Store) ApplySync(ctx context.Context, userID int64, st Settings, ch SyncChanges, now time.Time) error {
	at := func(t time.Time) time.Time {
		if t.IsZero() || t.After(now) {
			return now
		}
		return t
	}
	return s.inTx(ctx, func(tx *sql.Tx) error {
		if c := ch.Settings; c != nil {
			start, ok := parseClock(c.DayStartsAt)
			if _, err := time.LoadLocation(c.TimeZone); err == nil && c.TimeZone != "" && c.TimeZone != "Local" && ok && start <= 12*60 {
				if _, err := tx.ExecContext(ctx,
					`UPDATE user_settings SET time_zone = $2, day_starts_at = $3, changed_at = $4
					 WHERE user_id = $1 AND changed_at < $4`, userID, c.TimeZone, start, at(c.ChangedAt)); err != nil {
					return err
				}
			}
		}
		for _, uid := range ch.DeletedRoutines {
			if !validUID(uid) {
				continue
			}
			if _, err := tx.ExecContext(ctx,
				`UPDATE routines SET archived_at = now() WHERE uid = $1 AND user_id = $2 AND archived_at IS NULL`, uid, userID); err != nil {
				return err
			}
		}
		for _, c := range ch.Routines {
			name, err := cleanName(c.Name)
			startsAt, ok := parseClock(c.StartsAt)
			mask, maskErr := WeekdayMask(c.Weekdays)
			if !validUID(c.UID) || err != nil || !ok || maskErr != nil {
				continue
			}
			// A reminder is at the routine's start, whatever time an older
			// app sends.
			var nudge *int
			if c.NudgeAt != nil && *c.NudgeAt != "" {
				nudge = &startsAt
			}
			// The ON CONFLICT's WHERE leaves alone a routine of another user's
			// (uids are random, so only a bad client would send one) and one
			// changed later than this.
			if _, err := tx.ExecContext(ctx,
				`INSERT INTO routines (user_id, uid, name, starts_at, nudge_at, weekdays, created_at, changed_at)
				 SELECT $1::bigint, $2::uuid, $3::text, $4::int, $5::int, $6::int, $7::timestamptz, $8::timestamptz
				 WHERE NOT EXISTS (SELECT 1 FROM deleted_routines WHERE uid = $2::uuid)
				 ON CONFLICT (uid) DO UPDATE SET name = EXCLUDED.name, starts_at = EXCLUDED.starts_at,
				   nudge_at = EXCLUDED.nudge_at, weekdays = EXCLUDED.weekdays, changed_at = EXCLUDED.changed_at
				 WHERE routines.user_id = EXCLUDED.user_id AND routines.changed_at < EXCLUDED.changed_at`,
				userID, c.UID, name, startsAt, nudge, mask, at(c.CreatedAt), at(c.ChangedAt)); err != nil {
				return err
			}
		}
		for _, c := range ch.Items {
			name, err := cleanName(c.Name)
			if !validUID(c.UID) || !validUID(c.RoutineUID) || err != nil {
				continue
			}
			var archived *time.Time
			if c.ArchivedAt != nil {
				a := at(*c.ArchivedAt)
				archived = &a
			}
			var follows *string
			if c.FollowsUID != nil && validUID(*c.FollowsUID) {
				follows = c.FollowsUID
			}
			if _, err := tx.ExecContext(ctx,
				`INSERT INTO routine_items (routine_id, user_id, uid, name, position, created_at, archived_at, changed_at, follows_uid)
				 SELECT r.id, r.user_id, $3::uuid, $4::text, $5::int, $6::timestamptz, $7::timestamptz, $8::timestamptz, $9::uuid
				 FROM routines r WHERE r.uid = $2::uuid AND r.user_id = $1
				 ON CONFLICT (uid) DO UPDATE SET name = EXCLUDED.name, position = EXCLUDED.position,
				   archived_at = COALESCE(routine_items.archived_at, EXCLUDED.archived_at), changed_at = EXCLUDED.changed_at
				 WHERE routine_items.user_id = EXCLUDED.user_id AND routine_items.changed_at < EXCLUDED.changed_at`,
				userID, c.RoutineUID, c.UID, name, c.Position, at(c.CreatedAt), archived, at(c.ChangedAt), follows); err != nil {
				return err
			}
		}
		for _, c := range ch.Checks {
			if err := s.syncCheck(ctx, tx, userID, c, at(c.ChangedAt), now); err != nil {
				return err
			}
		}
		for _, c := range ch.DaysOff {
			if err := s.syncDayOff(ctx, tx, userID, c, at(c.ChangedAt), now); err != nil {
				return err
			}
		}
		return nil
	})
}

// syncDay reads a day a phone sent: YYYY-MM-DD, and not after tomorrow
// (wherever the user is, it's no later than that anywhere).
func syncDay(s string, now time.Time) (string, bool) {
	d, err := time.Parse(dayLayout, s)
	if err != nil || d.After(now.AddDate(0, 0, 2)) || d.Year() < 2000 {
		return "", false
	}
	return d.Format(dayLayout), true
}

// syncCheck ticks or unticks an item on a day, unless it was changed later here.
func (s *Store) syncCheck(ctx context.Context, tx *sql.Tx, userID int64, c SyncCheck, at, now time.Time) error {
	day, ok := syncDay(c.Day, now)
	if !ok || !validUID(c.ItemUID) {
		return nil
	}
	var itemID int64
	var last sql.NullTime
	err := tx.QueryRowContext(ctx,
		`SELECT i.id, GREATEST(
		   (SELECT checked_at FROM routine_checks WHERE item_id = i.id AND day = $3),
		   (SELECT changed_at FROM routine_unchecks WHERE item_id = i.id AND day = $3))
		 FROM routine_items i WHERE i.uid = $1 AND i.user_id = $2`, c.ItemUID, userID, day).Scan(&itemID, &last)
	if errors.Is(err, sql.ErrNoRows) {
		return nil // removed meanwhile, with its routine
	}
	if err != nil || (last.Valid && !last.Time.Before(at)) {
		return err
	}
	if c.Done {
		if _, err := tx.ExecContext(ctx,
			`INSERT INTO routine_checks (item_id, user_id, day, checked_at) VALUES ($1, $2, $3, $4)
			 ON CONFLICT (item_id, day) DO UPDATE SET checked_at = EXCLUDED.checked_at`, itemID, userID, day, at); err != nil {
			return err
		}
		_, err = tx.ExecContext(ctx, `DELETE FROM routine_unchecks WHERE item_id = $1 AND day = $2`, itemID, day)
		return err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM routine_checks WHERE item_id = $1 AND day = $2`, itemID, day); err != nil {
		return err
	}
	_, err = tx.ExecContext(ctx,
		`INSERT INTO routine_unchecks (item_id, user_id, day, changed_at) VALUES ($1, $2, $3, $4)
		 ON CONFLICT (item_id, day) DO UPDATE SET changed_at = EXCLUDED.changed_at`, itemID, userID, day, at)
	return err
}

// syncDayOff sets a routine aside on a day, or takes that back, unless it was changed later here.
func (s *Store) syncDayOff(ctx context.Context, tx *sql.Tx, userID int64, c SyncDayOff, at, now time.Time) error {
	day, ok := syncDay(c.Day, now)
	if !ok || !validUID(c.RoutineUID) {
		return nil
	}
	var routineID int64
	var last sql.NullTime
	err := tx.QueryRowContext(ctx,
		`SELECT r.id, GREATEST(
		   (SELECT changed_at FROM routine_days_off WHERE routine_id = r.id AND day = $3),
		   (SELECT changed_at FROM routine_days_on WHERE routine_id = r.id AND day = $3))
		 FROM routines r WHERE r.uid = $1 AND r.user_id = $2`, c.RoutineUID, userID, day).Scan(&routineID, &last)
	if errors.Is(err, sql.ErrNoRows) {
		return nil
	}
	if err != nil || (last.Valid && !last.Time.Before(at)) {
		return err
	}
	if c.Off {
		if _, err := tx.ExecContext(ctx,
			`INSERT INTO routine_days_off (routine_id, user_id, day, changed_at) VALUES ($1, $2, $3, $4)
			 ON CONFLICT (routine_id, day) DO UPDATE SET changed_at = EXCLUDED.changed_at`, routineID, userID, day, at); err != nil {
			return err
		}
		_, err = tx.ExecContext(ctx, `DELETE FROM routine_days_on WHERE routine_id = $1 AND day = $2`, routineID, day)
		return err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM routine_days_off WHERE routine_id = $1 AND day = $2`, routineID, day); err != nil {
		return err
	}
	_, err = tx.ExecContext(ctx,
		`INSERT INTO routine_days_on (routine_id, user_id, day, changed_at) VALUES ($1, $2, $3, $4)
		 ON CONFLICT (routine_id, day) DO UPDATE SET changed_at = EXCLUDED.changed_at`, routineID, userID, day, at)
	return err
}

// SyncSince is what changed after revision since, or everything when since
// is nil, read in one snapshot so it's whole up to the revision it gives.
// keeps says the phone keeps archived routines; to one that doesn't, an
// archived routine is deleted, and its items and days aren't sent.
func (s *Store) SyncSince(ctx context.Context, userID int64, st Settings, since *int64, keeps bool) (SyncResponse, error) {
	out := SyncResponse{Full: since == nil, Changes: SyncChanges{
		Routines: []SyncRoutine{}, Items: []SyncItem{}, Checks: []SyncCheck{}, DaysOff: []SyncDayOff{}, DeletedRoutines: []string{},
	}}
	after := int64(-1)
	if since != nil {
		after = *since
	}
	tx, err := s.db.BeginTx(ctx, &sql.TxOptions{Isolation: sql.LevelRepeatableRead, ReadOnly: true})
	if err != nil {
		return out, err
	}
	defer tx.Rollback()
	if err := tx.QueryRowContext(ctx, `SELECT sync_rev FROM users WHERE id = $1`, userID).Scan(&out.Rev); err != nil {
		return out, err
	}
	each := func(scan func(*sql.Rows) error, query string, args ...any) error {
		rows, err := tx.QueryContext(ctx, query, args...)
		if err != nil {
			return err
		}
		defer rows.Close()
		for rows.Next() {
			if err := scan(rows); err != nil {
				return err
			}
		}
		return rows.Err()
	}
	ch := &out.Changes

	var settingsRev int64
	var set SyncSettings
	var dayStart int
	if err := tx.QueryRowContext(ctx,
		`SELECT time_zone, day_starts_at, changed_at, rev FROM user_settings WHERE user_id = $1`, userID).
		Scan(&set.TimeZone, &dayStart, &set.ChangedAt, &settingsRev); err != nil {
		return out, err
	}
	if settingsRev > after {
		set.DayStartsAt = clock(dayStart)
		set.Since = st.since.Format(dayLayout)
		set.ChangedAt = set.ChangedAt.UTC()
		ch.Settings = &set
	}

	if err := each(func(rows *sql.Rows) error {
		var r SyncRoutine
		var startsAt, mask int
		var nudge sql.NullInt64
		var archived sql.NullTime
		if err := rows.Scan(&r.UID, &r.Name, &startsAt, &nudge, &mask, &r.CreatedAt, &r.ChangedAt, &archived); err != nil {
			return err
		}
		if archived.Valid {
			a := archived.Time.UTC()
			r.ArchivedAt = &a
		}
		r.StartsAt = clock(startsAt)
		if nudge.Valid {
			n := clock(int(nudge.Int64))
			r.NudgeAt = &n
		}
		r.Weekdays = weekdayList(mask)
		r.CreatedAt, r.ChangedAt = r.CreatedAt.UTC(), r.ChangedAt.UTC()
		ch.Routines = append(ch.Routines, r)
		return nil
	}, `SELECT uid, name, starts_at, nudge_at, weekdays, created_at, changed_at, archived_at
	    FROM routines WHERE user_id = $1 AND rev > $2 AND ($3 OR archived_at IS NULL) ORDER BY id`, userID, after, keeps); err != nil {
		return out, err
	}

	if err := each(func(rows *sql.Rows) error {
		var it SyncItem
		var archived sql.NullTime
		var follows sql.NullString
		if err := rows.Scan(&it.UID, &it.RoutineUID, &it.Name, &it.Position, &it.CreatedAt, &archived, &it.ChangedAt, &follows); err != nil {
			return err
		}
		if follows.Valid {
			it.FollowsUID = &follows.String
		}
		it.CreatedAt, it.ChangedAt = it.CreatedAt.UTC(), it.ChangedAt.UTC()
		if archived.Valid {
			a := archived.Time.UTC()
			it.ArchivedAt = &a
		}
		ch.Items = append(ch.Items, it)
		return nil
	}, `SELECT i.uid, r.uid, i.name, i.position, i.created_at, i.archived_at, i.changed_at, i.follows_uid::text
	    FROM routine_items i JOIN routines r ON r.id = i.routine_id
	    WHERE i.user_id = $1 AND i.rev > $2 AND ($3 OR r.archived_at IS NULL) ORDER BY i.id`, userID, after, keeps); err != nil {
		return out, err
	}

	// Unticks and days taken back only matter to a phone that may have the tick.
	// To a phone that doesn't keep archived routines, nothing of one.
	itemLive := ` AND ($3 OR i.routine_id IN (SELECT id FROM routines WHERE archived_at IS NULL))`
	routineLive := ` AND ($3 OR r.archived_at IS NULL)`
	checks := `SELECT i.uid, to_char(c.day, 'YYYY-MM-DD'), true, c.checked_at
	    FROM routine_checks c JOIN routine_items i ON i.id = c.item_id WHERE c.user_id = $1 AND c.rev > $2` + itemLive
	daysOff := `SELECT r.uid, to_char(d.day, 'YYYY-MM-DD'), true, d.changed_at
	    FROM routine_days_off d JOIN routines r ON r.id = d.routine_id WHERE d.user_id = $1 AND d.rev > $2` + routineLive
	if since != nil {
		checks += ` UNION ALL SELECT i.uid, to_char(u.day, 'YYYY-MM-DD'), false, u.changed_at
	    FROM routine_unchecks u JOIN routine_items i ON i.id = u.item_id WHERE u.user_id = $1 AND u.rev > $2` + itemLive
		daysOff += ` UNION ALL SELECT r.uid, to_char(d.day, 'YYYY-MM-DD'), false, d.changed_at
	    FROM routine_days_on d JOIN routines r ON r.id = d.routine_id WHERE d.user_id = $1 AND d.rev > $2` + routineLive
	}
	if err := each(func(rows *sql.Rows) error {
		var c SyncCheck
		err := rows.Scan(&c.ItemUID, &c.Day, &c.Done, &c.ChangedAt)
		c.ChangedAt = c.ChangedAt.UTC()
		ch.Checks = append(ch.Checks, c)
		return err
	}, checks, userID, after, keeps); err != nil {
		return out, err
	}
	if err := each(func(rows *sql.Rows) error {
		var d SyncDayOff
		err := rows.Scan(&d.RoutineUID, &d.Day, &d.Off, &d.ChangedAt)
		d.ChangedAt = d.ChangedAt.UTC()
		ch.DaysOff = append(ch.DaysOff, d)
		return err
	}, daysOff, userID, after, keeps); err != nil {
		return out, err
	}

	if since != nil {
		if err := each(func(rows *sql.Rows) error {
			var uid string
			err := rows.Scan(&uid)
			ch.DeletedRoutines = append(ch.DeletedRoutines, uid)
			return err
		}, `SELECT uid FROM deleted_routines WHERE user_id = $1 AND rev > $2
		    UNION ALL SELECT uid FROM routines WHERE user_id = $1 AND rev > $2 AND archived_at IS NOT NULL AND NOT $3`,
			userID, after, keeps); err != nil {
			return out, err
		}
	}
	if keeps {
		if err := each(func(rows *sql.Rows) error {
			var c SyncWeekdayChange
			var mask int
			if err := rows.Scan(&c.RoutineUID, &c.Day, &mask); err != nil {
				return err
			}
			c.Weekdays = weekdayList(mask)
			ch.WeekdayChanges = append(ch.WeekdayChanges, c)
			return nil
		}, `SELECT r.uid, to_char(c.day, 'YYYY-MM-DD'), c.weekdays
		    FROM routine_weekday_changes c JOIN routines r ON r.id = c.routine_id
		    WHERE c.user_id = $1 AND c.rev > $2 ORDER BY c.routine_id, c.day`, userID, after); err != nil {
			return out, err
		}
	}
	return out, tx.Commit()
}

// validUID is a UUID as text (any version), so a bad one is dropped rather than failing the sync.
func validUID(s string) bool {
	if len(s) != 36 {
		return false
	}
	for i, c := range s {
		switch i {
		case 8, 13, 18, 23:
			if c != '-' {
				return false
			}
		default:
			if !(c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F') {
				return false
			}
		}
	}
	return true
}
