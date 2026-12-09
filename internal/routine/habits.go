package routine

import (
	"context"
	"database/sql"
	"errors"
	"sort"
	"time"

	"github.com/rudnam/rudroutine/internal/db"
)

// Habits is History by habit: each item, followed across the routines it
// was moved between, with what happened on each day. What's changed later
// (a routine's days of the week, a routine deleted, an item moved) doesn't
// change past days: they're shown as they were.

type Habits struct {
	From string `json:"from"`
	To   string `json:"to"`
	// Routines are the current routines in the day's order, each with its
	// current habits; a routine with none isn't listed.
	Routines []HabitRoutine `json:"routines"`
	// Past are habits taken out of the routines (or whose routine was
	// deleted) in the last year, the latest first.
	Past []PastHabit `json:"past"`
}

type HabitRoutine struct {
	ID     int64   `json:"id"`
	Name   string  `json:"name"`
	Habits []Habit `json:"habits"`
}

// The days of a Habit, from From to To.
const (
	HabitDone   = "done"   // done that day
	HabitMissed = "missed" // expected and not done
	HabitToday  = "today"  // today, not done yet
	HabitNone   = ""       // nothing expected: before it began, a day off or set aside
)

type Habit struct {
	// ID is the item it is now.
	ID   int64    `json:"id"`
	Name string   `json:"name"`
	Days []string `json:"days"`
	// Done of Of: the days it was done, of those it was done or expected
	// (today counts only once it's done).
	Done int `json:"done"`
	Of   int `json:"of"`
}

type PastHabit struct {
	ID      int64  `json:"id"`
	Name    string `json:"name"`
	Routine string `json:"routine"`
	// From and To are its first and last days; Days how many there were.
	From string `json:"from"`
	To   string `json:"to"`
	Days int    `json:"days"`
}

// pastHabitsFor is how long a habit stays in Past after it ended.
const pastHabitsFor = 365

// weekdayChange: on days before day, the routine was on mask.
type weekdayChange struct {
	day  time.Time
	mask int
}

// maskOn is a routine's weekday mask on day d, given its mask now and its
// changes (oldest first).
func maskOn(now int, changes []weekdayChange, d time.Time) int {
	for _, c := range changes {
		if d.Before(c.day) {
			return c.mask
		}
	}
	return now
}

// weekdayChanges are each routine's changes of days of the week, oldest first.
func (s *Store) weekdayChanges(ctx context.Context, userID int64) (map[int64][]weekdayChange, error) {
	out := map[int64][]weekdayChange{}
	err := s.each(ctx, func(rows *sql.Rows) error {
		var id int64
		var day string
		var c weekdayChange
		if err := rows.Scan(&id, &day, &c.mask); err != nil {
			return err
		}
		var err error
		if c.day, err = time.Parse(dayLayout, day); err != nil {
			return err
		}
		out[id] = append(out[id], c)
		return nil
	}, `SELECT routine_id, to_char(day, 'YYYY-MM-DD'), weekdays FROM routine_weekday_changes
	    WHERE user_id = $1 ORDER BY routine_id, day`, userID)
	return out, err
}

// historyStart is the first day of the user's history: the day they
// started, or the first day they ticked something or set a routine aside,
// if that's earlier (a day changed afterwards).
func (s *Store) historyStart(ctx context.Context, userID int64, st Settings) (time.Time, error) {
	start := st.since
	var first sql.NullString
	if err := s.db.QueryRowContext(ctx,
		`SELECT to_char(min(day), 'YYYY-MM-DD') FROM (
		   SELECT day FROM routine_checks WHERE user_id = $1
		   UNION ALL SELECT day FROM routine_days_off WHERE user_id = $1) d`, userID).Scan(&first); err != nil {
		return start, err
	}
	if first.Valid {
		if d, err := time.Parse(dayLayout, first.String); err == nil && d.Before(start) {
			start = d
		}
	}
	return start, nil
}

// Habits is the habits' days from..to (inclusive); today is the user's day now.
func (s *Store) Habits(ctx context.Context, userID int64, st Settings, from, to, today time.Time) (Habits, error) {
	h := Habits{From: from.Format(dayLayout), To: to.Format(dayLayout), Routines: []HabitRoutine{}, Past: []PastHabit{}}
	start, err := s.historyStart(ctx, userID, st)
	if err != nil {
		return h, err
	}
	changes, err := s.weekdayChanges(ctx, userID)
	if err != nil {
		return h, err
	}

	// Every routine, deleted ones too.
	type routineRow struct {
		name     string
		weekdays int
		until    time.Time // the day it was deleted; zero if it wasn't
	}
	routines := map[int64]*routineRow{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var id int64
		var r routineRow
		var archived sql.NullTime
		if err := rows.Scan(&id, &r.name, &r.weekdays, &archived); err != nil {
			return err
		}
		if archived.Valid {
			r.until = st.dayOf(archived.Time)
		}
		routines[id] = &r
		return nil
	}, `SELECT id, name, weekdays, archived_at FROM routines WHERE user_id = $1`, userID); err != nil {
		return h, err
	}

	// Every item, with the days it was part of its routine: from (inclusive)
	// until (exclusive; zero while it still is).
	type span struct {
		id, routine  int64
		uid, follows string
		name         string
		from, until  time.Time
	}
	var items []*span
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var sp span
		var created time.Time
		var archived sql.NullTime
		var follows sql.NullString
		if err := rows.Scan(&sp.id, &sp.uid, &sp.routine, &sp.name, &created, &archived, &follows); err != nil {
			return err
		}
		sp.follows = follows.String
		sp.from = st.dayOf(created)
		if !sp.from.After(st.since) {
			// One of the routines the user started with: it was there from
			// the start of their history.
			sp.from = start
		}
		if archived.Valid {
			sp.until = st.dayOf(archived.Time)
		}
		if r := routines[sp.routine]; r != nil && !r.until.IsZero() && (sp.until.IsZero() || r.until.Before(sp.until)) {
			sp.until = r.until
		}
		items = append(items, &sp)
		return nil
	}, `SELECT id, uid::text, routine_id, name, created_at, archived_at, follows_uid::text
	    FROM routine_items WHERE user_id = $1 ORDER BY position, id`, userID); err != nil {
		return h, err
	}

	type key struct {
		id  int64
		day string
	}
	checked := map[key]bool{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var k key
		err := rows.Scan(&k.id, &k.day)
		checked[k] = true
		return err
	}, `SELECT item_id, to_char(day, 'YYYY-MM-DD') FROM routine_checks WHERE user_id = $1 AND day BETWEEN $2 AND $3`,
		userID, from.Format(dayLayout), to.Format(dayLayout)); err != nil {
		return h, err
	}
	off := map[key]bool{}
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var k key
		err := rows.Scan(&k.id, &k.day)
		off[k] = true
		return err
	}, `SELECT routine_id, to_char(day, 'YYYY-MM-DD') FROM routine_days_off WHERE user_id = $1 AND day BETWEEN $2 AND $3`,
		userID, from.Format(dayLayout), to.Format(dayLayout)); err != nil {
		return h, err
	}

	// A habit is an item that no other follows, with the items it follows.
	byUID := map[string]*span{}
	followed := map[string]bool{}
	for _, it := range items {
		byUID[it.uid] = it
		if it.follows != "" {
			followed[it.follows] = true
		}
	}
	chain := func(head *span) []*span {
		out := []*span{head}
		seen := map[string]bool{head.uid: true}
		for it := head; it.follows != "" && !seen[it.follows]; {
			prev := byUID[it.follows]
			if prev == nil {
				break
			}
			seen[prev.uid] = true
			out = append(out, prev)
			it = prev
		}
		return out
	}

	current := map[int64][]Habit{}
	for _, head := range items {
		if followed[head.uid] {
			continue
		}
		links := chain(head)
		if !head.until.IsZero() {
			// Past: from its first day to its last.
			first := head.from
			for _, it := range links {
				if it.from.Before(first) {
					first = it.from
				}
			}
			days := int(head.until.Sub(first).Hours()/24 + 0.5)
			if days <= 0 || !head.until.AddDate(0, 0, pastHabitsFor).After(today) {
				continue // never had a day, or ended over a year ago
			}
			name := ""
			if r := routines[head.routine]; r != nil {
				name = r.name
			}
			h.Past = append(h.Past, PastHabit{
				ID: head.id, Name: head.name, Routine: name,
				From: first.Format(dayLayout), To: head.until.AddDate(0, 0, -1).Format(dayLayout), Days: days,
			})
			continue
		}
		hb := Habit{ID: head.id, Name: head.name, Days: []string{}}
		for d := from; !d.After(to); d = d.AddDate(0, 0, 1) {
			ds := d.Format(dayLayout)
			var in *span // the item the habit was on d
			done := false
			for _, it := range links {
				if !d.Before(it.from) && (it.until.IsZero() || d.Before(it.until)) {
					in = it
				}
				if checked[key{it.id, ds}] {
					done = true
				}
			}
			state := HabitNone
			if in != nil {
				r := routines[in.routine]
				expected := r != nil && maskOn(r.weekdays, changes[in.routine], d)&weekdayBit(d) != 0 && !off[key{in.routine, ds}]
				switch {
				case done:
					state = HabitDone
					hb.Done++
					hb.Of++
				case !expected:
				case d.Before(today):
					state = HabitMissed
					hb.Of++
				case d.Equal(today):
					state = HabitToday
				}
			}
			hb.Days = append(hb.Days, state)
		}
		current[head.routine] = append(current[head.routine], hb)
	}

	live, err := s.Routines(ctx, userID, st)
	if err != nil {
		return h, err
	}
	for _, r := range live {
		if hs := current[r.ID]; len(hs) > 0 {
			h.Routines = append(h.Routines, HabitRoutine{ID: r.ID, Name: r.Name, Habits: hs})
		}
	}
	sort.SliceStable(h.Past, func(i, j int) bool { return h.Past[i].To > h.Past[j].To })
	return h, nil
}

// MoveItem moves an item to another routine, at its end. The item there is
// a new one that follows it, so the routine it was in keeps its past days
// and History shows the two as one habit. A tick today moves with it.
func (s *Store) MoveItem(ctx context.Context, userID, itemID, routineID int64, today time.Time) (Item, error) {
	var it Item
	err := s.inTx(ctx, func(tx *sql.Tx) error {
		var uid string
		var from int64
		err := tx.QueryRowContext(ctx,
			`SELECT id, uid::text, name, routine_id FROM routine_items
			 WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`+liveRoutine+` FOR UPDATE`,
			itemID, userID).Scan(&it.ID, &uid, &it.Name, &from)
		if errors.Is(err, sql.ErrNoRows) {
			return db.ErrNotFound
		}
		if err != nil || from == routineID {
			return err
		}
		var exists bool
		if err := tx.QueryRowContext(ctx,
			`SELECT EXISTS (SELECT 1 FROM routines WHERE id = $1 AND user_id = $2 AND archived_at IS NULL)`,
			routineID, userID).Scan(&exists); err != nil {
			return err
		}
		if !exists {
			return ErrNoSuchRoutine
		}
		if _, err := tx.ExecContext(ctx, `UPDATE routine_items SET archived_at = now() WHERE id = $1`, itemID); err != nil {
			return err
		}
		if err := tx.QueryRowContext(ctx,
			`INSERT INTO routine_items (routine_id, user_id, name, position, follows_uid)
			 VALUES ($1, $2, $3, COALESCE((SELECT max(position) + 1 FROM routine_items WHERE routine_id = $1), 0), $4::uuid)
			 RETURNING id`, routineID, userID, it.Name, uid).Scan(&it.ID); err != nil {
			return err
		}
		_, err = tx.ExecContext(ctx,
			`INSERT INTO routine_checks (item_id, user_id, day)
			 SELECT $1, user_id, day FROM routine_checks WHERE item_id = $2 AND day = $3
			 ON CONFLICT DO NOTHING`, it.ID, itemID, today.Format(dayLayout))
		return err
	})
	return it, err
}

// ErrNoSuchRoutine means a move named a routine that isn't the user's (or is gone).
var ErrNoSuchRoutine = errors.New("no such routine")

// HabitHistory is one habit's every day, from the first to today: what
// History opens when a habit is tapped.
type HabitHistory struct {
	ID      int64  `json:"id"`
	Name    string `json:"name"`
	Routine string `json:"routine"`
	// Days are from From (its first day) to To (today), as in Habit.
	From  string      `json:"from"`
	To    string      `json:"to"`
	Days  []string    `json:"days"`
	Moves []HabitMove `json:"moves"`
}

// HabitMove: on Day, the habit was moved from one routine to another.
type HabitMove struct {
	Day  string `json:"day"`
	From string `json:"from"`
	To   string `json:"to"`
}

// HabitHistory is the history of the habit that item id is now (a current
// item, in a routine not deleted); db.ErrNotFound otherwise.
func (s *Store) HabitHistory(ctx context.Context, userID int64, st Settings, id int64, today time.Time) (HabitHistory, error) {
	out := HabitHistory{ID: id, Days: []string{}, Moves: []HabitMove{}}
	// The items it was, the first first, with their routines' names.
	type link struct {
		created time.Time
		routine string
	}
	var links []link
	if err := s.each(ctx, func(rows *sql.Rows) error {
		var l link
		if err := rows.Scan(&l.created, &l.routine, &out.Name); err != nil {
			return err
		}
		links = append(links, l)
		return nil
	}, `WITH RECURSIVE chain AS (
	      SELECT id, follows_uid, routine_id, created_at, name, 0 AS n FROM routine_items
	       WHERE id = $1 AND user_id = $2 AND archived_at IS NULL`+liveRoutine+`
	      UNION ALL
	      SELECT i.id, i.follows_uid, i.routine_id, i.created_at, c.name, c.n + 1
	        FROM routine_items i JOIN chain c ON i.uid = c.follows_uid
	       WHERE i.user_id = $2 AND c.n < 1000)
	    SELECT c.created_at, r.name, c.name FROM chain c JOIN routines r ON r.id = c.routine_id ORDER BY c.n DESC`,
		id, userID); err != nil {
		return out, err
	}
	if len(links) == 0 {
		return out, db.ErrNotFound
	}
	out.Routine = links[len(links)-1].routine
	for i := 1; i < len(links); i++ {
		out.Moves = append(out.Moves, HabitMove{Day: st.dayOf(links[i].created).Format(dayLayout), From: links[i-1].routine, To: links[i].routine})
	}

	// As Habits: one of the routines the user started with was there from
	// the start of their history.
	start, err := s.historyStart(ctx, userID, st)
	if err != nil {
		return out, err
	}
	from := st.dayOf(links[0].created)
	if !from.After(st.since) || from.Before(start) {
		from = start
	}
	if from.After(today) {
		from = today
	}
	h, err := s.Habits(ctx, userID, st, from, today, today)
	if err != nil {
		return out, err
	}
	for _, r := range h.Routines {
		for _, hb := range r.Habits {
			if hb.ID == id {
				out.From, out.To, out.Days = h.From, h.To, hb.Days
				return out, nil
			}
		}
	}
	return out, db.ErrNotFound
}
