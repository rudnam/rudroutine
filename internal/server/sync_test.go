package server_test

import (
	"testing"
	"time"
)

type syncRoutineJSON struct {
	UID        string     `json:"uid"`
	Name       string     `json:"name"`
	StartsAt   string     `json:"starts_at"`
	NudgeAt    *string    `json:"nudge_at"`
	Weekdays   []int      `json:"weekdays"`
	CreatedAt  time.Time  `json:"created_at"`
	ChangedAt  time.Time  `json:"changed_at"`
	ArchivedAt *time.Time `json:"archived_at,omitempty"`
}

type syncItemJSON struct {
	UID        string     `json:"uid"`
	RoutineUID string     `json:"routine_uid"`
	Name       string     `json:"name"`
	Position   int        `json:"position"`
	CreatedAt  time.Time  `json:"created_at"`
	ArchivedAt *time.Time `json:"archived_at"`
	ChangedAt  time.Time  `json:"changed_at"`
}

type syncCheckJSON struct {
	ItemUID   string    `json:"item_uid"`
	Day       string    `json:"day"`
	Done      bool      `json:"done"`
	ChangedAt time.Time `json:"changed_at"`
}

type syncDayOffJSON struct {
	RoutineUID string    `json:"routine_uid"`
	Day        string    `json:"day"`
	Off        bool      `json:"off"`
	ChangedAt  time.Time `json:"changed_at"`
}

type syncChangesJSON struct {
	Routines        []syncRoutineJSON `json:"routines"`
	Items           []syncItemJSON    `json:"items"`
	Checks          []syncCheckJSON   `json:"checks"`
	DaysOff         []syncDayOffJSON  `json:"days_off"`
	DeletedRoutines []string          `json:"deleted_routines"`
	Settings        *struct {
		TimeZone    string    `json:"time_zone"`
		DayStartsAt string    `json:"day_starts_at"`
		Since       string    `json:"since,omitempty"`
		ChangedAt   time.Time `json:"changed_at"`
	} `json:"settings,omitempty"`
}

type syncJSON struct {
	Rev     int64           `json:"rev"`
	Full    bool            `json:"full"`
	Changes syncChangesJSON `json:"changes"`
}

// doSync sends changes (nil for none) after revision since (nil for everything).
func doSync(t *testing.T, c *client, since *int64, changes *syncChangesJSON) syncJSON {
	t.Helper()
	if changes == nil {
		changes = &syncChangesJSON{}
	}
	var out syncJSON
	if code := c.do("POST", "/api/sync", map[string]any{"since": since, "changes": changes}, &out); code != 200 {
		t.Fatalf("POST /api/sync: %d", code)
	}
	return out
}

func TestSyncEverythingThenChanges(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")

	first := doSync(t, c, nil, nil)
	ch := first.Changes
	if !first.Full || first.Rev == 0 || len(ch.Routines) != 2 || len(ch.Items) != 9 || ch.Settings == nil || ch.Settings.Since == "" {
		t.Fatalf("first sync: %+v", first)
	}
	for _, it := range ch.Items {
		if it.RoutineUID == "" || it.UID == "" || it.CreatedAt.IsZero() {
			t.Errorf("item: %+v", it)
		}
	}

	// Nothing changed: nothing comes back.
	again := doSync(t, c, &first.Rev, nil)
	if again.Full || again.Rev != first.Rev || len(again.Changes.Routines)+len(again.Changes.Items)+len(again.Changes.Checks) != 0 || again.Changes.Settings != nil {
		t.Errorf("no changes: %+v", again)
	}

	// A tick on the website, then an untick: the phone sees each.
	td := today(t, c)
	item := td.Routines[0].Items[0]
	c.do("PUT", "/api/checks", map[string]any{"item_id": item.ID, "done": true}, nil)
	ticked := doSync(t, c, &first.Rev, nil)
	if len(ticked.Changes.Checks) != 1 || !ticked.Changes.Checks[0].Done || ticked.Changes.Checks[0].Day != td.Day {
		t.Fatalf("tick: %+v", ticked.Changes.Checks)
	}
	itemUID := ticked.Changes.Checks[0].ItemUID
	c.do("PUT", "/api/checks", map[string]any{"item_id": item.ID, "done": false}, nil)
	unticked := doSync(t, c, &ticked.Rev, nil)
	if len(unticked.Changes.Checks) != 1 || unticked.Changes.Checks[0].Done || unticked.Changes.Checks[0].ItemUID != itemUID {
		t.Fatalf("untick: %+v", unticked.Changes.Checks)
	}

	// A rename and a removed item on the website.
	c.do("PUT", "/api/items/"+itoa(item.ID), map[string]string{"name": "Renamed"}, nil)
	c.do("DELETE", "/api/items/"+itoa(td.Routines[0].Items[1].ID), nil, nil)
	edited := doSync(t, c, &unticked.Rev, nil)
	if len(edited.Changes.Items) != 2 {
		t.Fatalf("edits: %+v", edited.Changes.Items)
	}
	for _, it := range edited.Changes.Items {
		if (it.Name == "Renamed") == (it.ArchivedAt != nil) {
			t.Errorf("edited item: %+v", it)
		}
	}

	// Deleted on the website: the phone is told.
	c.do("DELETE", "/api/routines/"+itoa(td.Routines[1].ID), nil, nil)
	deleted := doSync(t, c, &edited.Rev, nil)
	if len(deleted.Changes.DeletedRoutines) != 1 {
		t.Errorf("deleted: %+v", deleted.Changes)
	}
}

func TestSyncFromThePhone(t *testing.T) {
	ts := newTestServer(t)
	c := newClient(t, ts)
	c.signup("a@example.com")
	first := doSync(t, c, nil, nil)
	day := first.Changes.Settings
	td := today(t, c)
	now := time.Now().UTC()

	// A routine made offline, with items, one ticked, and a day set aside.
	// Its reminder, from an older app, is an hour in: it's kept at the start.
	nudge := "13:00"
	r := syncRoutineJSON{UID: "0b6f1c3e-6d55-4b8e-9f0a-7d1c2e3f4a5b", Name: "Lunch", StartsAt: "12:00", NudgeAt: &nudge, Weekdays: []int{1, 2, 3, 4, 5, 6, 7}, CreatedAt: now, ChangedAt: now}
	items := []syncItemJSON{
		{UID: "1b6f1c3e-6d55-4b8e-9f0a-7d1c2e3f4a5b", RoutineUID: r.UID, Name: "Walk", Position: 0, CreatedAt: now, ChangedAt: now},
		{UID: "2b6f1c3e-6d55-4b8e-9f0a-7d1c2e3f4a5b", RoutineUID: r.UID, Name: "Eat", Position: 1, CreatedAt: now, ChangedAt: now},
	}
	out := doSync(t, c, &first.Rev, &syncChangesJSON{
		Routines: []syncRoutineJSON{r},
		Items:    items,
		Checks:   []syncCheckJSON{{ItemUID: items[0].UID, Day: td.Day, Done: true, ChangedAt: now}},
		DaysOff:  []syncDayOffJSON{{RoutineUID: first.Changes.Routines[0].UID, Day: td.Day, Off: true, ChangedAt: now}},
	})
	if len(out.Changes.Routines) != 1 || out.Changes.Routines[0].UID != r.UID || len(out.Changes.Items) != 2 {
		t.Errorf("echo: %+v", out.Changes)
	}
	if n := out.Changes.Routines[0].NudgeAt; n == nil || *n != "12:00" {
		t.Errorf("reminder from the phone: %v, want 12:00 (its start)", n)
	}
	td = today(t, c)
	var lunch *struct{ done, total int }
	for _, rt := range td.Routines {
		if rt.Name == "Lunch" {
			lunch = &struct{ done, total int }{}
			for _, it := range rt.Items {
				lunch.total++
				if it.Done {
					lunch.done++
				}
			}
		}
		if rt.Name == "Morning" && !rt.Off {
			t.Errorf("morning not set aside")
		}
	}
	if lunch == nil || lunch.done != 1 || lunch.total != 2 {
		t.Errorf("lunch on the website: %+v", lunch)
	}

	// An older change loses to a newer one made on the website; a newer one wins.
	morning := td.Routines[0]
	c.do("PUT", "/api/routines/"+itoa(morning.ID), map[string]any{"name": "Web", "starts_at": "06:00", "nudge_at": nil}, nil)
	old := first.Changes.Routines[0]
	old.Name, old.ChangedAt = "Phone (old)", now.Add(-time.Hour)
	doSync(t, c, &out.Rev, &syncChangesJSON{Routines: []syncRoutineJSON{old}})
	if got := routineNamed(t, c, morning.ID); got != "Web" {
		t.Errorf("older change won: %q", got)
	}
	old.Name, old.ChangedAt = "Phone (new)", time.Now().UTC()
	doSync(t, c, &out.Rev, &syncChangesJSON{Routines: []syncRoutineJSON{old}})
	if got := routineNamed(t, c, morning.ID); got != "Phone (new)" {
		t.Errorf("newer change lost: %q", got)
	}
	// A time ahead of the server's counts as now, so it can't win forever.
	old.Name, old.ChangedAt = "Future", time.Now().Add(24*time.Hour)
	doSync(t, c, &out.Rev, &syncChangesJSON{Routines: []syncRoutineJSON{old}})
	c.do("PUT", "/api/routines/"+itoa(morning.ID), map[string]any{"name": "Later", "starts_at": "06:00", "nudge_at": nil}, nil)
	if got := routineNamed(t, c, morning.ID); got != "Later" {
		t.Errorf("after a change from the future: %q", got)
	}

	// Deleted on the phone; a change sent later doesn't bring it back.
	doSync(t, c, &out.Rev, &syncChangesJSON{DeletedRoutines: []string{r.UID}})
	r.Name, r.ChangedAt = "Back?", time.Now().UTC()
	doSync(t, c, &out.Rev, &syncChangesJSON{Routines: []syncRoutineJSON{r}, Items: items[:1]})
	for _, rt := range today(t, c).Routines {
		if rt.Name == "Lunch" || rt.Name == "Back?" {
			t.Errorf("deleted routine is back: %+v", rt)
		}
	}

	// Settings, and things that aren't valid, which are dropped.
	settings := *day
	settings.DayStartsAt, settings.ChangedAt = "05:00", time.Now().UTC()
	bad := doSync(t, c, &out.Rev, &syncChangesJSON{
		Settings: &settings,
		Routines: []syncRoutineJSON{{UID: "not-a-uid", Name: "x", StartsAt: "12:00", Weekdays: []int{1}}, {UID: "3b6f1c3e-6d55-4b8e-9f0a-7d1c2e3f4a5b", Name: "", StartsAt: "12:00", Weekdays: []int{1}}},
		Checks:   []syncCheckJSON{{ItemUID: items[0].UID, Day: "someday", Done: true}},
	})
	if bad.Changes.Settings == nil || bad.Changes.Settings.DayStartsAt != "05:00" {
		t.Errorf("settings: %+v", bad.Changes.Settings)
	}
}

func TestSyncIsPerUser(t *testing.T) {
	ts := newTestServer(t)
	alice, bob := newClient(t, ts), newClient(t, ts)
	alice.signup("alice@example.com")
	bob.signup("bob@example.com")
	a := doSync(t, alice, nil, nil)
	doSync(t, bob, nil, nil)

	// Bob names Alice's routine and item: nothing of hers changes.
	r := a.Changes.Routines[0]
	r.Name, r.ChangedAt = "Bob's now", time.Now().UTC()
	it := a.Changes.Items[0]
	it.Name, it.ChangedAt = "Bob's item", time.Now().UTC()
	doSync(t, bob, nil, &syncChangesJSON{
		Routines:        []syncRoutineJSON{r},
		Items:           []syncItemJSON{it},
		Checks:          []syncCheckJSON{{ItemUID: it.UID, Day: a.Changes.Settings.Since, Done: true, ChangedAt: time.Now().UTC()}},
		DeletedRoutines: []string{a.Changes.Routines[1].UID},
	})
	after := doSync(t, alice, &a.Rev, nil)
	if len(after.Changes.Routines)+len(after.Changes.Items)+len(after.Changes.Checks)+len(after.Changes.DeletedRoutines) != 0 {
		t.Errorf("bob changed alice's routines: %+v", after.Changes)
	}
	if b := doSync(t, bob, nil, nil); len(b.Changes.Routines) != 2 {
		t.Errorf("bob's routines: %+v", b.Changes.Routines)
	}
}

func TestSyncNeedsSignIn(t *testing.T) {
	ts := newTestServer(t)
	if code := newClient(t, ts).do("POST", "/api/sync", map[string]any{"since": nil}, nil); code != 401 {
		t.Errorf("signed out: %d", code)
	}
}

func routineNamed(t *testing.T, c *client, id int64) string {
	t.Helper()
	var rs []struct {
		ID   int64  `json:"id"`
		Name string `json:"name"`
	}
	c.do("GET", "/api/routines", nil, &rs)
	for _, r := range rs {
		if r.ID == id {
			return r.Name
		}
	}
	return ""
}
