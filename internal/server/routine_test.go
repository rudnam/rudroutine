package server_test

import (
	"fmt"
	"testing"
	"time"
)

type todayJSON struct {
	Day              string `json:"day"`
	Now              string `json:"now"`
	CurrentRoutineID int64  `json:"current_routine_id"`
	Routines         []struct {
		ID       int64   `json:"id"`
		Name     string  `json:"name"`
		StartsAt string  `json:"starts_at"`
		NudgeAt  *string `json:"nudge_at"`
		Off      bool    `json:"off"`
		Items    []struct {
			ID   int64  `json:"id"`
			Name string `json:"name"`
			Done bool   `json:"done"`
		} `json:"items"`
	} `json:"routines"`
}

type historyJSON struct {
	From     string `json:"from"`
	To       string `json:"to"`
	Routines []struct {
		ID   int64  `json:"id"`
		Name string `json:"name"`
		Days []struct {
			Day   string `json:"day"`
			Done  int    `json:"done"`
			Total int    `json:"total"`
			Off   bool   `json:"off"`
			Rest  bool   `json:"rest"`
		} `json:"days"`
		MostMissed []struct {
			ItemID int64  `json:"item_id"`
			Name   string `json:"name"`
			Missed int    `json:"missed"`
			Of     int    `json:"of"`
		} `json:"most_missed"`
	} `json:"routines"`
}

type settingsJSON struct {
	TimeZone    string `json:"time_zone"`
	DayStartsAt string `json:"day_starts_at"`
}

func today(t *testing.T, c *client) todayJSON {
	t.Helper()
	var td todayJSON
	if code := c.do("GET", "/api/today", nil, &td); code != 200 {
		t.Fatalf("GET /api/today: %d", code)
	}
	return td
}

func TestNewUserStartsWithMorningAndEvening(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	c.headers["X-Time-Zone"] = "Asia/Tokyo"
	td := today(t, c)
	if len(td.Routines) != 2 || td.Routines[0].Name != "Morning" || td.Routines[1].Name != "Evening" {
		t.Fatalf("routines: %+v", td.Routines)
	}
	m := td.Routines[0]
	if len(m.Items) != 5 || m.Items[0].Name != "Make the bed" || m.Items[4].Name != "Wash face" || m.Items[0].Done {
		t.Errorf("morning items: %+v", m.Items)
	}
	if m.NudgeAt == nil || *m.NudgeAt != "06:00" || *td.Routines[1].NudgeAt != "20:00" {
		t.Errorf("nudges: %v %v", m.NudgeAt, td.Routines[1].NudgeAt)
	}
	if td.CurrentRoutineID != m.ID && td.CurrentRoutineID != td.Routines[1].ID {
		t.Errorf("current routine %d", td.CurrentRoutineID)
	}
	var st settingsJSON
	c.do("GET", "/api/settings", nil, &st)
	if st.TimeZone != "Asia/Tokyo" || st.DayStartsAt != "04:00" {
		t.Errorf("settings: %+v", st)
	}

	// Deleting every routine doesn't bring the defaults back.
	for _, r := range td.Routines {
		if code := c.do("DELETE", fmt.Sprintf("/api/routines/%d", r.ID), nil, nil); code != 204 {
			t.Fatalf("delete routine: %d", code)
		}
	}
	if td := today(t, c); len(td.Routines) != 0 || td.CurrentRoutineID != 0 {
		t.Errorf("after deleting all: %+v", td)
	}
}

func TestTickingItems(t *testing.T) {
	ts := newTestServer(t)
	alice, bob := newClient(t, ts), newClient(t, ts)
	alice.signup("alice@example.com")
	bob.signup("bob@example.com")
	td := today(t, alice)
	item := td.Routines[0].Items[1]

	tick := func(c *client, id int64, day string, done bool) int {
		return c.do("PUT", "/api/checks", map[string]any{"item_id": id, "day": day, "done": done}, nil)
	}
	if code := tick(alice, item.ID, "", true); code != 204 {
		t.Fatalf("tick: %d", code)
	}
	if code := tick(alice, item.ID, td.Day, true); code != 204 { // again: no change
		t.Fatalf("tick again: %d", code)
	}
	if got := today(t, alice).Routines[0].Items[1]; !got.Done {
		t.Errorf("not ticked: %+v", got)
	}
	// Bob can't tick Alice's item, or tell it exists.
	if code := tick(bob, item.ID, "", true); code != 404 {
		t.Errorf("bob ticks alice's item: %d, want 404", code)
	}
	if code := tick(alice, item.ID, "", false); code != 204 {
		t.Fatalf("untick: %d", code)
	}
	if got := today(t, alice).Routines[0].Items[1]; got.Done {
		t.Errorf("still ticked: %+v", got)
	}

	// Yesterday can be changed; tomorrow and long ago can't.
	d, _ := time.Parse("2006-01-02", td.Day)
	yesterday := d.AddDate(0, 0, -1).Format("2006-01-02")
	if code := tick(alice, item.ID, yesterday, true); code != 204 {
		t.Errorf("tick yesterday: %d", code)
	}
	var y todayJSON
	if alice.do("GET", "/api/today?day="+yesterday, nil, &y); y.Day != yesterday || !y.Routines[0].Items[1].Done {
		t.Errorf("yesterday: %+v", y)
	}
	for _, bad := range []string{d.AddDate(0, 0, 1).Format("2006-01-02"), d.AddDate(0, 0, -31).Format("2006-01-02"), "28/11/2026"} {
		if code := tick(alice, item.ID, bad, true); code != 400 {
			t.Errorf("tick %s: %d, want 400", bad, code)
		}
	}
}

func TestNotToday(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	evening := today(t, c).Routines[1]
	if code := c.do("PUT", "/api/days-off", map[string]any{"routine_id": evening.ID, "off": true}, nil); code != 204 {
		t.Fatalf("not today: %d", code)
	}
	if td := today(t, c); !td.Routines[1].Off || td.Routines[0].Off {
		t.Errorf("off: %+v", td.Routines)
	}
	if code := c.do("PUT", "/api/days-off", map[string]any{"routine_id": evening.ID, "off": false}, nil); code != 204 {
		t.Fatalf("back on: %d", code)
	}
	if td := today(t, c); td.Routines[1].Off {
		t.Error("still off")
	}
	other := newClient(t, ts)
	other.signup("b@example.com")
	if code := other.do("PUT", "/api/days-off", map[string]any{"routine_id": evening.ID, "off": true}, nil); code != 404 {
		t.Errorf("someone else's routine: %d, want 404", code)
	}
}

func TestHistory(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	td := today(t, c)
	morning := td.Routines[0]
	d, _ := time.Parse("2006-01-02", td.Day)
	day := func(back int) string { return d.AddDate(0, 0, -back).Format("2006-01-02") }

	// Three days ago: all done but stretching (item 2). Two days ago: only the
	// toilet. Yesterday: set aside. Today: everything, which isn't over yet.
	for i, it := range morning.Items {
		if i != 2 {
			c.do("PUT", "/api/checks", map[string]any{"item_id": it.ID, "day": day(3), "done": true}, nil)
		}
		c.do("PUT", "/api/checks", map[string]any{"item_id": it.ID, "done": true}, nil)
	}
	c.do("PUT", "/api/checks", map[string]any{"item_id": morning.Items[0].ID, "day": day(2), "done": true}, nil)
	c.do("PUT", "/api/days-off", map[string]any{"routine_id": morning.ID, "day": day(1), "off": true}, nil)

	var h historyJSON
	if code := c.do("GET", "/api/history?days=10", nil, &h); code != 200 {
		t.Fatalf("history: %d", code)
	}
	// It starts at the first day anything was ticked, not ten days back.
	if h.From != day(3) || h.To != td.Day {
		t.Errorf("from %s to %s, want %s to %s", h.From, h.To, day(3), td.Day)
	}
	m := h.Routines[0]
	want := []struct {
		done, total int
		off         bool
	}{{4, 5, false}, {1, 5, false}, {0, 5, true}, {5, 5, false}}
	if len(m.Days) != len(want) {
		t.Fatalf("days: %+v", m.Days)
	}
	for i, w := range want {
		if got := m.Days[i]; got.Done != w.done || got.Total != w.total || got.Off != w.off {
			t.Errorf("day %s: %+v, want %+v", got.Day, got, w)
		}
	}
	// Stretching was missed on both days that counted; the others once.
	if len(m.MostMissed) != 3 || m.MostMissed[0].Name != "Stretch" || m.MostMissed[0].Missed != 2 || m.MostMissed[0].Of != 2 {
		t.Errorf("most missed: %+v", m.MostMissed)
	}

	// A removed item stays in the past, and leaves today's total.
	if code := c.do("DELETE", fmt.Sprintf("/api/items/%d", morning.Items[2].ID), nil, nil); code != 204 {
		t.Fatalf("remove item: %d", code)
	}
	c.do("GET", "/api/history?days=10", nil, &h)
	if days := h.Routines[0].Days; days[0].Total != 5 || days[len(days)-1].Total != 4 {
		t.Errorf("after removing an item: %+v", days)
	}
	if code := c.do("GET", "/api/history?days=0", nil, nil); code != 400 {
		t.Errorf("days=0: %d, want 400", code)
	}
}

func TestCreatingARoutineWithItems(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	today(t, c)

	var r struct {
		ID    int64
		Items []struct {
			ID   int64
			Name string
		}
	}
	body := map[string]any{"name": "Gym", "starts_at": "18:00", "nudge_at": nil, "items": []string{" Shoes ", "Water", "Towel"}}
	if code := c.do("POST", "/api/routines", body, &r); code != 201 || len(r.Items) != 3 || r.Items[0].Name != "Shoes" || r.Items[0].ID == 0 {
		t.Fatalf("create with items: %d %+v", code, r)
	}
	td := today(t, c)
	for _, got := range td.Routines {
		if got.Name != "Gym" {
			continue
		}
		if len(got.Items) != 3 || got.Items[0].Name != "Shoes" || got.Items[1].Name != "Water" || got.Items[2].Name != "Towel" {
			t.Errorf("items in the order given: %+v", got.Items)
		}
		return
	}
	t.Errorf("no Gym routine today: %+v", td.Routines)
}

func TestWeekdays(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	td := today(t, c)
	day, _ := time.Parse("2006-01-02", td.Day)
	iso := (int(day.Weekday())+6)%7 + 1 // today, 1 (Monday) to 7 (Sunday)
	other := iso%7 + 1                  // tomorrow's day of the week

	var r struct {
		ID       int64
		Weekdays []int `json:"weekdays"`
	}
	body := map[string]any{"name": "Gym", "starts_at": "18:00", "nudge_at": nil, "weekdays": []int{other}}
	if code := c.do("POST", "/api/routines", body, &r); code != 201 || len(r.Weekdays) != 1 || r.Weekdays[0] != other {
		t.Fatalf("create on one day: %d %+v", code, r)
	}
	has := func(td todayJSON) bool {
		for _, x := range td.Routines {
			if x.ID == r.ID {
				return true
			}
		}
		return false
	}
	if has(today(t, c)) {
		t.Errorf("a routine for another day of the week is on today")
	}
	var raw struct {
		Resting []struct{ ID int64 } `json:"resting"`
	}
	if c.do("GET", "/api/today", nil, &raw); len(raw.Resting) != 1 || raw.Resting[0].ID != r.ID {
		t.Errorf("resting today: %+v", raw.Resting)
	}
	// Left out (as older apps do), the days stay as they were.
	path := fmt.Sprintf("/api/routines/%d", r.ID)
	if code := c.do("PUT", path, map[string]any{"name": "Gym", "starts_at": "18:30", "nudge_at": nil}, nil); code != 204 {
		t.Fatalf("update without weekdays: %d", code)
	}
	if has(today(t, c)) {
		t.Errorf("an update without weekdays put it on every day")
	}
	var h historyJSON
	c.do("GET", "/api/history?days=1", nil, &h)
	for _, rh := range h.Routines {
		if rh.ID == r.ID && (len(rh.Days) != 1 || !rh.Days[0].Rest || !rh.Days[0].Off) {
			t.Errorf("today in its history: %+v", rh.Days)
		}
	}
	if code := c.do("PUT", path, map[string]any{"name": "Gym", "starts_at": "18:30", "nudge_at": nil, "weekdays": []int{iso, other}}, nil); code != 204 {
		t.Fatalf("update with weekdays: %d", code)
	}
	if !has(today(t, c)) {
		t.Errorf("on today now, but not shown")
	}
	for _, bad := range [][]int{{}, {0}, {8}} {
		if code := c.do("PUT", path, map[string]any{"name": "Gym", "starts_at": "18:30", "weekdays": bad}, nil); code != 400 {
			t.Errorf("weekdays %v: %d, want 400", bad, code)
		}
	}
	var all []struct {
		ID       int64
		Weekdays []int `json:"weekdays"`
	}
	c.do("GET", "/api/routines", nil, &all)
	if len(all) == 0 || len(all[0].Weekdays) != 7 {
		t.Errorf("routines made before have every day: %+v", all)
	}
}

func TestEditingRoutines(t *testing.T) {
	ts := newTestServer(t)
	c, other := newClient(t, ts), newClient(t, ts)
	c.signup("a@example.com")
	other.signup("b@example.com")
	today(t, c)

	var r struct {
		ID      int64
		NudgeAt *string `json:"nudge_at"`
	}
	// The reminder is at the routine's start, whatever time is sent.
	if code := c.do("POST", "/api/routines", map[string]any{"name": " Lunch ", "starts_at": "12:00", "nudge_at": "13:00"}, &r); code != 201 || *r.NudgeAt != "12:00" {
		t.Fatalf("create: %d %+v", code, r)
	}
	path := fmt.Sprintf("/api/routines/%d", r.ID)
	// It moves with the start.
	if code := c.do("PUT", path, map[string]any{"name": "Lunch", "starts_at": "12:15", "nudge_at": "12:00"}, nil); code != 204 {
		t.Fatalf("move: %d", code)
	}
	if n := today(t, c).Routines[1].NudgeAt; n == nil || *n != "12:15" {
		t.Errorf("reminder after moving the start: %v, want 12:15", n)
	}
	var a, b struct{ ID int64 }
	c.do("POST", path+"/items", map[string]string{"name": "Walk"}, &a)
	c.do("POST", path+"/items", map[string]string{"name": "Water"}, &b)
	if code := c.do("PUT", path+"/order", map[string]any{"item_ids": []int64{b.ID, a.ID}}, nil); code != 204 {
		t.Fatalf("reorder: %d", code)
	}
	if code := c.do("PUT", path+"/order", map[string]any{"item_ids": []int64{b.ID}}, nil); code != 409 {
		t.Errorf("reorder with an item missing: %d, want 409", code)
	}
	if code := c.do("PUT", fmt.Sprintf("/api/items/%d", a.ID), map[string]string{"name": "Long walk"}, nil); code != 204 {
		t.Errorf("rename: %d", code)
	}
	if code := c.do("PUT", path, map[string]any{"name": "Lunch", "starts_at": "11:30", "nudge_at": nil}, nil); code != 204 {
		t.Errorf("update: %d", code)
	}
	td := today(t, c)
	if len(td.Routines) != 3 || td.Routines[1].Name != "Lunch" || td.Routines[1].NudgeAt != nil ||
		td.Routines[1].Items[0].Name != "Water" || td.Routines[1].Items[1].Name != "Long walk" {
		t.Errorf("routines in the day's order: %+v", td.Routines)
	}

	// Someone else's routine and items are 404s.
	for _, req := range []struct {
		method, path string
		body         any
	}{
		{"PUT", path, map[string]any{"name": "x", "starts_at": "11:00"}},
		{"DELETE", path, nil},
		{"POST", path + "/items", map[string]string{"name": "x"}},
		{"PUT", path + "/order", map[string]any{"item_ids": []int64{a.ID, b.ID}}},
		{"PUT", fmt.Sprintf("/api/items/%d", a.ID), map[string]string{"name": "x"}},
		{"DELETE", fmt.Sprintf("/api/items/%d", a.ID), nil},
	} {
		if code := other.do(req.method, req.path, req.body, nil); code != 404 {
			t.Errorf("%s %s by someone else: %d, want 404", req.method, req.path, code)
		}
	}

	// Validation.
	for _, body := range []map[string]any{
		{"name": "", "starts_at": "06:00"},
		{"name": "x", "starts_at": "6am"},
		{"name": "x", "starts_at": "24:00"},
		{"name": "x", "starts_at": "06:00", "nudge_at": "late"},
		{"name": "x", "starts_at": "06:00", "items": []string{"ok", " "}},
		{"name": "x", "starts_at": "06:00", "items": make([]string, 51)},
	} {
		if code := c.do("POST", "/api/routines", body, nil); code != 400 {
			t.Errorf("create %v: %d, want 400", body, code)
		}
	}
	if code := c.do("PUT", "/api/settings", map[string]string{"time_zone": "Mars/Base", "day_starts_at": "04:00"}, nil); code != 400 {
		t.Errorf("bad zone: %d", code)
	}
	if code := c.do("PUT", "/api/settings", map[string]string{"time_zone": "Asia/Manila", "day_starts_at": "13:00"}, nil); code != 400 {
		t.Errorf("day starting in the afternoon: %d", code)
	}
	var st settingsJSON
	if code := c.do("PUT", "/api/settings", map[string]string{"time_zone": "Asia/Manila", "day_starts_at": "03:30"}, &st); code != 200 || st.TimeZone != "Asia/Manila" || st.DayStartsAt != "03:30" {
		t.Errorf("settings: %d %+v", code, st)
	}
}

func TestRoutinesNeedSignIn(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	for _, p := range []string{"/api/today", "/api/history", "/api/routines", "/api/settings"} {
		if code := c.do("GET", p, nil, nil); code != 401 {
			t.Errorf("GET %s: %d, want 401", p, code)
		}
	}
}
