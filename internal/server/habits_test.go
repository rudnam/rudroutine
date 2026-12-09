package server_test

import (
	"fmt"
	"slices"
	"testing"
	"time"
)

type habitsJSON struct {
	From     string `json:"from"`
	To       string `json:"to"`
	Routines []struct {
		ID     int64  `json:"id"`
		Name   string `json:"name"`
		Habits []struct {
			ID   int64    `json:"id"`
			Name string   `json:"name"`
			Days []string `json:"days"`
			Done int      `json:"done"`
			Of   int      `json:"of"`
		} `json:"habits"`
	} `json:"routines"`
	Past []struct {
		ID      int64  `json:"id"`
		Name    string `json:"name"`
		Routine string `json:"routine"`
		From    string `json:"from"`
		To      string `json:"to"`
		Days    int    `json:"days"`
	} `json:"past"`
}

func habits(t *testing.T, c *client, days int) habitsJSON {
	t.Helper()
	var h habitsJSON
	if code := c.do("GET", fmt.Sprintf("/api/habits?days=%d", days), nil, &h); code != 200 {
		t.Fatalf("GET /api/habits: %d", code)
	}
	return h
}

// Moving an item, deleting a routine and changing its days of the week
// leave past days as they were.
func TestHabits(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	td := today(t, c)
	morning, evening := td.Routines[0], td.Routines[1]
	d, _ := time.Parse("2006-01-02", td.Day)
	day := func(back int) string { return d.AddDate(0, 0, -back).Format("2006-01-02") }

	// Three days ago: all done but stretching (item 2). Two days ago: only
	// the bed. Yesterday: set aside. Today: the bed.
	for i, it := range morning.Items {
		if i != 2 {
			c.do("PUT", "/api/checks", map[string]any{"item_id": it.ID, "day": day(3), "done": true}, nil)
		}
	}
	bed := morning.Items[0]
	c.do("PUT", "/api/checks", map[string]any{"item_id": bed.ID, "day": day(2), "done": true}, nil)
	c.do("PUT", "/api/checks", map[string]any{"item_id": bed.ID, "done": true}, nil)
	c.do("PUT", "/api/days-off", map[string]any{"routine_id": morning.ID, "day": day(1), "off": true}, nil)

	h := habits(t, c, 4)
	if h.From != day(3) || h.To != td.Day || len(h.Routines) != 2 || h.Routines[0].Name != "Morning" || len(h.Routines[0].Habits) != 5 {
		t.Fatalf("habits: %+v", h)
	}
	got := h.Routines[0].Habits
	if want := []string{"done", "done", "", "done"}; got[0].Name != "Make the bed" || !slices.Equal(got[0].Days, want) || got[0].Done != 3 || got[0].Of != 3 {
		t.Errorf("the bed: %+v, want days %q, 3 of 3", got[0], want)
	}
	if want := []string{"missed", "missed", "", "today"}; !slices.Equal(got[2].Days, want) || got[2].Done != 0 || got[2].Of != 2 {
		t.Errorf("stretching: %+v, want days %q, 0 of 2", got[2], want)
	}
	if len(h.Past) != 0 {
		t.Errorf("past: %+v", h.Past)
	}

	// Moved to the evening: a new item there, with today's tick, and still one habit.
	var moved struct {
		ID   int64  `json:"id"`
		Name string `json:"name"`
	}
	if code := c.do("POST", fmt.Sprintf("/api/items/%d/move", bed.ID), map[string]any{"routine_id": evening.ID}, &moved); code != 200 || moved.ID == bed.ID || moved.Name != bed.Name {
		t.Fatalf("move: %d %+v", code, moved)
	}
	td = today(t, c)
	if n := len(td.Routines[0].Items); n != 4 {
		t.Errorf("morning after the move: %d items", n)
	}
	if ev := td.Routines[1].Items; ev[len(ev)-1].ID != moved.ID || !ev[len(ev)-1].Done {
		t.Errorf("evening after the move: %+v", ev)
	}
	h = habits(t, c, 4)
	if len(h.Routines[0].Habits) != 4 || len(h.Past) != 0 {
		t.Fatalf("after the move: %+v", h)
	}
	ev := h.Routines[1].Habits
	if last := ev[len(ev)-1]; last.ID != moved.ID || !slices.Equal(last.Days, []string{"done", "done", "", "done"}) || last.Done != 3 {
		t.Errorf("moved habit: %+v", last)
	}
	if code := c.do("POST", fmt.Sprintf("/api/items/%d/move", bed.ID), map[string]any{"routine_id": morning.ID}, nil); code != 404 {
		t.Errorf("moving an item that was moved: %d, want 404", code)
	}
	if code := c.do("POST", fmt.Sprintf("/api/items/%d/move", moved.ID), map[string]any{"routine_id": 999999}, nil); code != 400 {
		t.Errorf("moving to no routine: %d, want 400", code)
	}

	// Its whole history: from the start, with the move.
	var hh struct {
		Name, Routine, From, To string
		Days                    []string
		Moves                   []struct{ Day, From, To string }
	}
	if code := c.do("GET", fmt.Sprintf("/api/habits/%d", moved.ID), nil, &hh); code != 200 {
		t.Fatalf("GET /api/habits/{id}: %d", code)
	}
	if hh.Name != bed.Name || hh.Routine != "Evening" || hh.From != day(3) || hh.To != td.Day || !slices.Equal(hh.Days, []string{"done", "done", "", "done"}) {
		t.Errorf("habit history: %+v", hh)
	}
	if len(hh.Moves) != 1 || hh.Moves[0].Day != td.Day || hh.Moves[0].From != "Morning" || hh.Moves[0].To != "Evening" {
		t.Errorf("moves: %+v", hh.Moves)
	}
	if code := c.do("GET", fmt.Sprintf("/api/habits/%d", bed.ID), nil, nil); code != 404 {
		t.Errorf("the item it was moved from: %d, want 404", code)
	}

	// Changing the evening's days of the week: from today on. Before, it was every day.
	iso := (int(d.Weekday())+6)%7 + 1
	other := iso%7 + 1
	evPath := fmt.Sprintf("/api/routines/%d", evening.ID)
	if code := c.do("PUT", evPath, map[string]any{"name": "Evening", "starts_at": "20:00", "nudge_at": nil, "weekdays": []int{other}}, nil); code != 204 {
		t.Fatalf("change weekdays: %d", code)
	}
	h = habits(t, c, 4)
	if tidy := h.Routines[1].Habits[0]; !slices.Equal(tidy.Days, []string{"missed", "missed", "missed", ""}) {
		t.Errorf("tidying up after the change of days: %+v", tidy.Days)
	}
	var old historyJSON
	c.do("GET", "/api/history?days=4", nil, &old)
	for _, r := range old.Routines {
		if r.ID == evening.ID && (r.Days[0].Rest || !r.Days[len(r.Days)-1].Rest) {
			t.Errorf("evening's history after the change of days: %+v", r.Days)
		}
	}

	// Deleting the morning: its items become past habits.
	if code := c.do("DELETE", fmt.Sprintf("/api/routines/%d", morning.ID), nil, nil); code != 204 {
		t.Fatalf("delete: %d", code)
	}
	for _, r := range today(t, c).Routines {
		if r.ID == morning.ID {
			t.Errorf("a deleted routine is on today")
		}
	}
	mPath := fmt.Sprintf("/api/routines/%d", morning.ID)
	for _, call := range []struct {
		method, path string
		body         any
	}{
		{"DELETE", mPath, nil},
		{"PUT", mPath, map[string]any{"name": "M", "starts_at": "06:00", "nudge_at": nil}},
		{"POST", mPath + "/items", map[string]any{"name": "X"}},
		{"PUT", "/api/days-off", map[string]any{"routine_id": morning.ID, "off": true}},
		{"PUT", "/api/checks", map[string]any{"item_id": morning.Items[1].ID, "done": true}},
	} {
		if code := c.do(call.method, call.path, call.body, nil); code != 404 {
			t.Errorf("%s %s on a deleted routine: %d, want 404", call.method, call.path, code)
		}
	}
	h = habits(t, c, 4)
	if len(h.Routines) != 1 || h.Routines[0].ID != evening.ID || len(h.Past) != 4 {
		t.Fatalf("after deleting the morning: %+v", h)
	}
	for _, p := range h.Past {
		if p.Routine != "Morning" || p.From != day(3) || p.To != day(1) || p.Days != 3 {
			t.Errorf("past habit: %+v", p)
		}
	}
}

// A phone that keeps archived routines gets them, with changes of days and
// moved items; an older one is told they're deleted.
func TestSyncArchivedRoutines(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	td := today(t, c)
	morning, evening := td.Routines[0], td.Routines[1]

	syncAs := func(keeps bool, since *int64, changes *syncChangesJSON) syncJSON {
		t.Helper()
		if changes == nil {
			changes = &syncChangesJSON{}
		}
		var out syncJSON
		if code := c.do("POST", "/api/sync", map[string]any{"since": since, "changes": changes, "keeps_archived": keeps}, &out); code != 200 {
			t.Fatalf("POST /api/sync: %d", code)
		}
		return out
	}
	first := syncAs(true, nil, nil)
	var eveningUID string
	for _, r := range first.Changes.Routines {
		if r.Name == "Evening" {
			eveningUID = r.UID
		}
	}

	c.do("DELETE", fmt.Sprintf("/api/routines/%d", evening.ID), nil, nil)
	older := syncAs(false, &first.Rev, nil)
	if !slices.Equal(older.Changes.DeletedRoutines, []string{eveningUID}) || len(older.Changes.Routines) != 0 {
		t.Errorf("to an older phone: %+v", older.Changes)
	}
	newer := syncAs(true, &first.Rev, nil)
	if len(newer.Changes.DeletedRoutines) != 0 || len(newer.Changes.Routines) != 1 || newer.Changes.Routines[0].ArchivedAt == nil {
		t.Errorf("to a newer phone: %+v", newer.Changes)
	}
	if full := syncAs(false, nil, nil); len(full.Changes.Routines) != 1 || len(full.Changes.Items) != 5 {
		t.Errorf("everything, to an older phone: %d routines, %d items", len(full.Changes.Routines), len(full.Changes.Items))
	}
	if full := syncAs(true, nil, nil); len(full.Changes.Routines) != 2 || len(full.Changes.Items) != 9 {
		t.Errorf("everything, to a newer phone: %d routines, %d items", len(full.Changes.Routines), len(full.Changes.Items))
	}

	// A change of days, and a moved item.
	c.do("PUT", fmt.Sprintf("/api/routines/%d", morning.ID), map[string]any{"name": "Morning", "starts_at": "06:00", "nudge_at": nil, "weekdays": []int{1, 2, 3, 4, 5}}, nil)
	c.do("POST", "/api/routines", map[string]any{"name": "Gym", "starts_at": "18:00", "nudge_at": nil}, nil)
	td = today(t, c)
	var gym int64
	for _, r := range td.Routines {
		if r.Name == "Gym" {
			gym = r.ID
		}
	}
	if gym == 0 {
		t.Fatalf("no gym today: %+v", td.Routines)
	}
	c.do("POST", fmt.Sprintf("/api/items/%d/move", morning.Items[1].ID), map[string]any{"routine_id": gym}, nil)
	var changes struct {
		Changes struct {
			Items []struct {
				UID        string     `json:"uid"`
				ArchivedAt *time.Time `json:"archived_at"`
				FollowsUID *string    `json:"follows_uid"`
			} `json:"items"`
			WeekdayChanges []struct {
				RoutineUID string `json:"routine_uid"`
				Day        string `json:"day"`
				Weekdays   []int  `json:"weekdays"`
			} `json:"weekday_changes"`
		} `json:"changes"`
	}
	c.do("POST", "/api/sync", map[string]any{"since": newer.Rev, "changes": map[string]any{}, "keeps_archived": true}, &changes)
	if wc := changes.Changes.WeekdayChanges; len(wc) != 1 || wc[0].Day != td.Day || len(wc[0].Weekdays) != 7 {
		t.Errorf("weekday changes: %+v", wc)
	}
	var oldUID, follows string
	for _, it := range changes.Changes.Items {
		if it.ArchivedAt != nil {
			oldUID = it.UID
		}
		if it.FollowsUID != nil {
			follows = *it.FollowsUID
		}
	}
	if oldUID == "" || follows != oldUID {
		t.Errorf("moved item: %+v", changes.Changes.Items)
	}

	// The phone deletes the morning: it's archived here.
	var morningUID string
	for _, r := range first.Changes.Routines {
		if r.Name == "Morning" {
			morningUID = r.UID
		}
	}
	// (This account started today, so the morning has no past day to show:
	// TestHabits covers past habits.)
	after := syncAs(true, &newer.Rev, &syncChangesJSON{DeletedRoutines: []string{morningUID}})
	h := habits(t, c, 7)
	if len(h.Routines) != 1 || h.Routines[0].Name != "Gym" {
		t.Errorf("after the phone deleted the morning: %+v", h)
	}
	again := syncAs(true, &after.Rev, nil)
	archived := false
	for _, r := range append(after.Changes.Routines, again.Changes.Routines...) {
		archived = archived || (r.UID == morningUID && r.ArchivedAt != nil)
	}
	if !archived {
		t.Errorf("the morning, archived, wasn't sent back: %+v %+v", after.Changes.Routines, again.Changes.Routines)
	}
}
