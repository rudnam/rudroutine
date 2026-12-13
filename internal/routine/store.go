// Package routine is the app's feature: routines (ordered checklists, such
// as a morning and an evening routine) whose items are ticked once a day,
// a "not today" for days a routine is set aside, and the history of both.
package routine

import (
	"context"
	"database/sql"
	"errors"
	"sort"
	"time"

	"github.com/rudnam/rudroutine/internal/db"
)

type Routine struct {
	ID   int64  `json:"id"`
	Name string `json:"name"`
	// StartsAt (HH:MM) is when this becomes the routine the app opens to.
	StartsAt string `json:"starts_at"`
	// NudgeAt (HH:MM) is when the phone reminds you, unless it's done: the
	// routine's start, StartsAt, or null for no reminder.
	NudgeAt *string `json:"nudge_at"`
	// Weekdays are the days of the week it's on, 1 (Monday) to 7 (Sunday).
	// On other days it isn't part of the day at all.
	Weekdays []int  `json:"weekdays"`
	Items    []Item `json:"items"`

	startsAt int
	weekdays int // mask: bit 0 is Monday
}

type Item struct {
	ID   int64  `json:"id"`
	Name string `json:"name"`
}

// Store scopes every query by user ID, so one user can never read or change
// another user's routines.
type Store struct{ db *sql.DB }

func NewStore(conn *sql.DB) *Store { return &Store{db: conn} }

// ---------- Settings, and the routines a new user starts with ----------

type defaultRoutine struct {
	name     string
	startsAt int
	items    []string
}

var defaults = map[string][]defaultRoutine{
	"en": {
		{"Morning", 6 * 60, []string{"Make the bed", "Drink a glass of water", "Stretch", "Brush teeth", "Wash face"}},
		{"Evening", 20 * 60, []string{"Tidy up", "Get tomorrow ready", "Brush teeth", "Put the phone away"}},
	},
	"ja": {
		{"朝", 6 * 60, []string{"ベッドを整える", "水を一杯飲む", "ストレッチ", "歯みがき", "顔を洗う"}},
		{"夜", 20 * 60, []string{"片付ける", "明日の準備", "歯みがき", "スマホを置く"}},
	},
}

// Settings returns the user's settings. The first time, it sets the user
// up: their settings, in zone if it's a valid IANA name, and the default
// routines, in lang ("en" or "ja").
func (s *Store) Settings(ctx context.Context, userID int64, zone, lang string) (Settings, error) {
	st, err := s.readSettings(ctx, userID)
	if !errors.Is(err, db.ErrNotFound) {
		return st, err
	}
	if _, err := time.LoadLocation(zone); err != nil || zone == "" || zone == "Local" {
		zone = "UTC"
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return st, err
	}
	defer tx.Rollback()
	res, err := tx.ExecContext(ctx,
		`INSERT INTO user_settings (user_id, time_zone) VALUES ($1, $2) ON CONFLICT DO NOTHING`, userID, zone)
	if err != nil {
		return st, err
	}
	if n, _ := res.RowsAffected(); n == 1 {
		list, ok := defaults[lang]
		if !ok {
			list = defaults["en"]
		}
		for _, d := range list {
			var id int64
			if err := tx.QueryRowContext(ctx,
				`INSERT INTO routines (user_id, name, starts_at, nudge_at) VALUES ($1, $2, $3, $3) RETURNING id`,
				userID, d.name, d.startsAt).Scan(&id); err != nil {
				return st, err
			}
			for i, name := range d.items {
				if _, err := tx.ExecContext(ctx,
					`INSERT INTO routine_items (routine_id, user_id, name, position) VALUES ($1, $2, $3, $4)`,
					id, userID, name, i); err != nil {
					return st, err
				}
			}
		}
	}
	if err := tx.Commit(); err != nil {
		return st, err
	}
	return s.readSettings(ctx, userID)
}

func (s *Store) readSettings(ctx context.Context, userID int64) (Settings, error) {
	var st Settings
	var created time.Time
	err := s.db.QueryRowContext(ctx,
		`SELECT time_zone, day_starts_at, created_at FROM user_settings WHERE user_id = $1`, userID).
		Scan(&st.TimeZone, &st.dayStart, &created)
	if errors.Is(err, sql.ErrNoRows) {
		return st, db.ErrNotFound
	}
	if err != nil {
		return st, err
	}
	if st.loc, err = time.LoadLocation(st.TimeZone); err != nil {
		st.loc = time.UTC
	}
	st.DayStartsAt = clock(st.dayStart)
	st.since = st.dayOf(created)
	return st, nil
}

func (s *Store) UpdateSettings(ctx context.Context, userID int64, zone string, dayStart int) error {
	_, err := s.db.ExecContext(ctx,
		`UPDATE user_settings SET time_zone = $2, day_starts_at = $3 WHERE user_id = $1`, userID, zone, dayStart)
	return err
}

// ---------- Routines and items ----------

// Routines returns the user's routines in the order the day goes through
// them, each with its items in order.
func (s *Store) Routines(ctx context.Context, userID int64, st Settings) ([]Routine, error) {
	rows, err := s.db.QueryContext(ctx,
		`SELECT id, name, starts_at, nudge_at, weekdays FROM routines WHERE user_id = $1 AND archived_at IS NULL ORDER BY starts_at, id`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Routine{}
	byID := map[int64]int{}
	for rows.Next() {
		var r Routine
		var nudge sql.NullInt64
		if err := rows.Scan(&r.ID, &r.Name, &r.startsAt, &nudge, &r.weekdays); err != nil {
			return nil, err
		}
		r.StartsAt = clock(r.startsAt)
		r.Weekdays = weekdayList(r.weekdays)
		if nudge.Valid {
			n := clock(int(nudge.Int64))
			r.NudgeAt = &n
		}
		r.Items = []Item{}
		byID[r.ID] = len(out)
		out = append(out, r)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	rows.Close()

	items, err := s.db.QueryContext(ctx,
		`SELECT id, routine_id, name FROM routine_items
		 WHERE user_id = $1 AND archived_at IS NULL ORDER BY position, id`, userID)
	if err != nil {
		return nil, err
	}
	defer items.Close()
	for items.Next() {
		var it Item
		var routineID int64
		if err := items.Scan(&it.ID, &routineID, &it.Name); err != nil {
			return nil, err
		}
		if i, ok := byID[routineID]; ok {
			out[i].Items = append(out[i].Items, it)
		}
	}
	if err := items.Err(); err != nil {
		return nil, err
	}
	st.sortRoutines(out)
	return out, nil
}

// CreateRoutine adds a routine, with its first items in order, in one go.
// remind has the phone remind at its start, unless it's done; weekdays is a
// weekday mask (AllWeekdays for every day).
func (s *Store) CreateRoutine(ctx context.Context, userID int64, name string, startsAt int, remind bool, weekdays int, items []string) (int64, []Item, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return 0, nil, err
	}
	defer tx.Rollback()
	var id int64
	if err := tx.QueryRowContext(ctx,
		`INSERT INTO routines (user_id, name, starts_at, nudge_at, weekdays) VALUES ($1, $2, $3, CASE WHEN $4 THEN $3::int END, $5) RETURNING id`,
		userID, name, startsAt, remind, weekdays).Scan(&id); err != nil {
		return 0, nil, err
	}
	out := make([]Item, len(items))
	for i, n := range items {
		out[i].Name = n
		if err := tx.QueryRowContext(ctx,
			`INSERT INTO routine_items (routine_id, user_id, name, position) VALUES ($1, $2, $3, $4) RETURNING id`,
			id, userID, n, i).Scan(&out[i].ID); err != nil {
			return 0, nil, err
		}
	}
	return id, out, tx.Commit()
}

// UpdateRoutine changes a routine; weekdays (a mask) only when it isn't nil.
// With remind, the phone reminds at its start (moving with it).
func (s *Store) UpdateRoutine(ctx context.Context, userID, id int64, name string, startsAt int, remind bool, weekdays *int) error {
	return affected(s.db.ExecContext(ctx,
		`UPDATE routines SET name = $3, starts_at = $4, nudge_at = CASE WHEN $5 THEN $4::int END, weekdays = COALESCE($6, weekdays)
		 WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`,
		id, userID, name, startsAt, remind, weekdays))
}

// DeleteRoutine takes a routine away: it's archived, so it leaves Today and
// Routines, and its items' days stay in History (as past habits).
func (s *Store) DeleteRoutine(ctx context.Context, userID, id int64) error {
	return affected(s.db.ExecContext(ctx,
		`UPDATE routines SET archived_at = now() WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`, id, userID))
}

// AddItem adds an item at the end of a routine.
func (s *Store) AddItem(ctx context.Context, userID, routineID int64, name string) (Item, error) {
	it := Item{Name: name}
	err := s.db.QueryRowContext(ctx,
		`INSERT INTO routine_items (routine_id, user_id, name, position)
		 SELECT r.id, r.user_id, $3, COALESCE((SELECT max(position) + 1 FROM routine_items WHERE routine_id = r.id), 0)
		 FROM routines r WHERE r.id = $1 AND r.user_id = $2 AND r.archived_at IS NULL
		 RETURNING id`, routineID, userID, name).Scan(&it.ID)
	if errors.Is(err, sql.ErrNoRows) {
		return it, db.ErrNotFound
	}
	return it, err
}

func (s *Store) RenameItem(ctx context.Context, userID, id int64, name string) error {
	return affected(s.db.ExecContext(ctx,
		`UPDATE routine_items SET name = $3 WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`+liveRoutine, id, userID, name))
}

// ArchiveItem takes an item out of its routine. Past days keep it.
func (s *Store) ArchiveItem(ctx context.Context, userID, id int64) error {
	return affected(s.db.ExecContext(ctx,
		`UPDATE routine_items SET archived_at = now() WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`+liveRoutine, id, userID))
}

// ReorderItems puts a routine's items in the order of ids, which must be
// exactly its current items.
func (s *Store) ReorderItems(ctx context.Context, userID, routineID int64, ids []int64) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	var exists bool
	if err := tx.QueryRowContext(ctx,
		`SELECT EXISTS (SELECT 1 FROM routines WHERE id = $1 AND user_id = $2 AND archived_at IS NULL)`, routineID, userID).Scan(&exists); err != nil {
		return err
	}
	if !exists {
		return db.ErrNotFound
	}
	rows, err := tx.QueryContext(ctx,
		`SELECT i.id FROM routine_items i JOIN routines r ON r.id = i.routine_id
		 WHERE r.id = $1 AND r.user_id = $2 AND i.archived_at IS NULL FOR UPDATE OF i`, routineID, userID)
	if err != nil {
		return err
	}
	have := map[int64]bool{}
	for rows.Next() {
		var id int64
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return err
		}
		have[id] = true
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return err
	}
	if len(ids) != len(have) {
		return ErrItemsChanged
	}
	for i, id := range ids {
		if !have[id] {
			return ErrItemsChanged
		}
		delete(have, id)
		if _, err := tx.ExecContext(ctx, `UPDATE routine_items SET position = $2 WHERE id = $1`, id, i); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// liveRoutine, after a condition on routine_items, keeps to items whose
// routine isn't archived.
const liveRoutine = ` AND routine_id IN (SELECT id FROM routines WHERE archived_at IS NULL)`

// ErrItemsChanged means a reorder didn't name exactly the routine's items.
var ErrItemsChanged = errors.New("the items have changed")

// ---------- A day ----------

type DayRoutine struct {
	Routine
	// Off is "not today": the routine is set aside for this day.
	Off   bool      `json:"off"`
	Items []DayItem `json:"items"`
}

type DayItem struct {
	Item
	Done bool `json:"done"`
}

// Day returns the user's routines on a day (those on that day of the
// week), with what was ticked, and the ones resting that day.
func (s *Store) Day(ctx context.Context, userID int64, st Settings, day time.Time) ([]DayRoutine, []Routine, error) {
	all, err := s.Routines(ctx, userID, st)
	if err != nil {
		return nil, nil, err
	}
	rs := make([]Routine, 0, len(all))
	resting := []Routine{}
	for _, r := range all {
		if r.onDay(day) {
			rs = append(rs, r)
		} else {
			resting = append(resting, r)
		}
	}
	done := map[int64]bool{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var id int64
		err := rows.Scan(&id)
		done[id] = true
		return err
	}, `SELECT item_id FROM routine_checks WHERE user_id = $1 AND day = $2`, userID, day.Format(dayLayout)); err != nil {
		return nil, nil, err
	}
	off := map[int64]bool{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var id int64
		err := rows.Scan(&id)
		off[id] = true
		return err
	}, `SELECT routine_id FROM routine_days_off WHERE user_id = $1 AND day = $2`, userID, day.Format(dayLayout)); err != nil {
		return nil, nil, err
	}
	out := make([]DayRoutine, len(rs))
	for i, r := range rs {
		out[i] = DayRoutine{Routine: r, Off: off[r.ID], Items: make([]DayItem, len(r.Items))}
		for j, it := range r.Items {
			out[i].Items[j] = DayItem{Item: it, Done: done[it.ID]}
		}
	}
	return out, resting, nil
}

// SetCheck ticks or unticks an item on a day.
func (s *Store) SetCheck(ctx context.Context, userID, itemID int64, day time.Time, done bool) error {
	var exists bool
	if err := s.db.QueryRowContext(ctx,
		`SELECT EXISTS (SELECT 1 FROM routine_items WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`+liveRoutine+`)`,
		itemID, userID).Scan(&exists); err != nil {
		return err
	}
	if !exists {
		return db.ErrNotFound
	}
	day1 := day.Format(dayLayout)
	// The other row goes, so a phone sees the untick (sync.go).
	if done {
		return s.inTx(ctx, func(tx *sql.Tx) error {
			if _, err := tx.ExecContext(ctx,
				`INSERT INTO routine_checks (item_id, user_id, day) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING`,
				itemID, userID, day1); err != nil {
				return err
			}
			_, err := tx.ExecContext(ctx, `DELETE FROM routine_unchecks WHERE item_id = $1 AND day = $2`, itemID, day1)
			return err
		})
	}
	return s.inTx(ctx, func(tx *sql.Tx) error {
		if _, err := tx.ExecContext(ctx,
			`DELETE FROM routine_checks WHERE item_id = $1 AND user_id = $2 AND day = $3`, itemID, userID, day1); err != nil {
			return err
		}
		_, err := tx.ExecContext(ctx,
			`INSERT INTO routine_unchecks (item_id, user_id, day) VALUES ($1, $2, $3)
			 ON CONFLICT (item_id, day) DO UPDATE SET changed_at = now()`, itemID, userID, day1)
		return err
	})
}

// SetOff sets a routine aside for a day ("not today"), or takes that back.
func (s *Store) SetOff(ctx context.Context, userID, routineID int64, day time.Time, off bool) error {
	var exists bool
	if err := s.db.QueryRowContext(ctx,
		`SELECT EXISTS (SELECT 1 FROM routines WHERE id = $1 AND user_id = $2 AND archived_at IS NULL)`, routineID, userID).Scan(&exists); err != nil {
		return err
	}
	if !exists {
		return db.ErrNotFound
	}
	day1 := day.Format(dayLayout)
	if off {
		return s.inTx(ctx, func(tx *sql.Tx) error {
			if _, err := tx.ExecContext(ctx,
				`INSERT INTO routine_days_off (routine_id, user_id, day) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING`,
				routineID, userID, day1); err != nil {
				return err
			}
			_, err := tx.ExecContext(ctx, `DELETE FROM routine_days_on WHERE routine_id = $1 AND day = $2`, routineID, day1)
			return err
		})
	}
	return s.inTx(ctx, func(tx *sql.Tx) error {
		if _, err := tx.ExecContext(ctx,
			`DELETE FROM routine_days_off WHERE routine_id = $1 AND user_id = $2 AND day = $3`, routineID, userID, day1); err != nil {
			return err
		}
		_, err := tx.ExecContext(ctx,
			`INSERT INTO routine_days_on (routine_id, user_id, day) VALUES ($1, $2, $3)
			 ON CONFLICT (routine_id, day) DO UPDATE SET changed_at = now()`, routineID, userID, day1)
		return err
	})
}

// ---------- History ----------

type History struct {
	From     string           `json:"from"`
	To       string           `json:"to"`
	Routines []RoutineHistory `json:"routines"`
}

type RoutineHistory struct {
	ID   int64  `json:"id"`
	Name string `json:"name"`
	// Days are oldest first, from the day the user started (or From).
	Days []DayResult `json:"days"`
	// MostMissed are the items left undone most often on past days that
	// weren't set aside, most first, at most three, none never missed.
	MostMissed []Missed `json:"most_missed"`
}

type DayResult struct {
	Day   string `json:"day"`
	Done  int    `json:"done"`
	Total int    `json:"total"`
	Off   bool   `json:"off"`
	// Rest is a day of the week the routine isn't on (its weekdays). Off
	// is also true then, so apps that don't know Rest show it as set aside.
	Rest bool `json:"rest,omitempty"`
}

type Missed struct {
	ItemID int64  `json:"item_id"`
	Name   string `json:"name"`
	Missed int    `json:"missed"`
	// Of is the number of days it could have been done.
	Of int `json:"of"`
}

// History summarises the days from..to (inclusive). today is the user's
// day now: it shows, but doesn't count as missed while it's still going.
func (s *Store) History(ctx context.Context, userID int64, st Settings, from, to, today time.Time) (History, error) {
	start, err := s.historyStart(ctx, userID, st)
	if err != nil {
		return History{}, err
	}
	changes, err := s.weekdayChanges(ctx, userID)
	if err != nil {
		return History{}, err
	}
	if from.Before(start) {
		from = start
	}
	h := History{From: from.Format(dayLayout), To: to.Format(dayLayout), Routines: []RoutineHistory{}}
	rs, err := s.Routines(ctx, userID, st)
	if err != nil {
		return h, err
	}

	// Every item, archived or not, with the days it was part of its routine.
	type span struct {
		id, routine int64
		name        string
		from, until time.Time // until is exclusive; zero while not archived
	}
	var items []span
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var sp span
		var created time.Time
		var archived sql.NullTime
		if err := rows.Scan(&sp.id, &sp.routine, &sp.name, &created, &archived); err != nil {
			return err
		}
		sp.from = st.dayOf(created)
		if !sp.from.After(st.since) {
			// One of the routines the user started with: it was there
			// from the start of their history.
			sp.from = start
		}
		if archived.Valid {
			sp.until = st.dayOf(archived.Time)
		}
		items = append(items, sp)
		return nil
	}, `SELECT id, routine_id, name, created_at, archived_at FROM routine_items WHERE user_id = $1 ORDER BY position, id`, userID); err != nil {
		return h, err
	}

	type key struct {
		id  int64
		day string
	}
	checked := map[key]bool{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var k key
		var d time.Time
		err := rows.Scan(&k.id, &d)
		k.day = d.Format(dayLayout)
		checked[k] = true
		return err
	}, `SELECT item_id, day FROM routine_checks WHERE user_id = $1 AND day BETWEEN $2 AND $3`, userID, from.Format(dayLayout), to.Format(dayLayout)); err != nil {
		return h, err
	}
	off := map[key]bool{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var k key
		var d time.Time
		err := rows.Scan(&k.id, &d)
		k.day = d.Format(dayLayout)
		off[k] = true
		return err
	}, `SELECT routine_id, day FROM routine_days_off WHERE user_id = $1 AND day BETWEEN $2 AND $3`, userID, from.Format(dayLayout), to.Format(dayLayout)); err != nil {
		return h, err
	}

	for _, r := range rs {
		rh := RoutineHistory{ID: r.ID, Name: r.Name, Days: []DayResult{}, MostMissed: []Missed{}}
		missed := map[int64]*Missed{}
		var order []int64
		for d := from; !d.After(to); d = d.AddDate(0, 0, 1) {
			ds := d.Format(dayLayout)
			res := DayResult{Day: ds, Off: off[key{r.ID, ds}]}
			if maskOn(r.weekdays, changes[r.ID], d)&weekdayBit(d) == 0 {
				res.Off, res.Rest = true, true
			}
			for _, it := range items {
				if it.routine != r.ID || d.Before(it.from) || (!it.until.IsZero() && !d.Before(it.until)) {
					continue
				}
				res.Total++
				done := checked[key{it.id, ds}]
				if done {
					res.Done++
				}
				if res.Off || !d.Before(today) {
					continue
				}
				m := missed[it.id]
				if m == nil {
					m = &Missed{ItemID: it.id, Name: it.name}
					missed[it.id] = m
					order = append(order, it.id)
				}
				m.Of++
				if !done {
					m.Missed++
				}
			}
			rh.Days = append(rh.Days, res)
		}
		for _, id := range order {
			if m := missed[id]; m.Missed > 0 {
				rh.MostMissed = append(rh.MostMissed, *m)
			}
		}
		sort.SliceStable(rh.MostMissed, func(i, j int) bool { return rh.MostMissed[i].Missed > rh.MostMissed[j].Missed })
		if len(rh.MostMissed) > 3 {
			rh.MostMissed = rh.MostMissed[:3]
		}
		h.Routines = append(h.Routines, rh)
	}
	return h, nil
}

// ---------- helpers ----------

// each runs query and calls scan for every row.
func (s *Store) each(ctx context.Context, scan func(*sql.Rows) error, query string, args ...any) error {
	rows, err := s.db.QueryContext(ctx, query, args...)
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

// inTx runs fn in a transaction, committed if it returns nil.
func (s *Store) inTx(ctx context.Context, fn func(*sql.Tx) error) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if err := fn(tx); err != nil {
		return err
	}
	return tx.Commit()
}

// affected turns "no row changed" into db.ErrNotFound.
func affected(res sql.Result, err error) error {
	if err != nil {
		return err
	}
	if n, err := res.RowsAffected(); err != nil {
		return err
	} else if n == 0 {
		return db.ErrNotFound
	}
	return nil
}
