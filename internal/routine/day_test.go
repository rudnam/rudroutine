package routine

import (
	"testing"
	"time"
)

func TestDayStartsAtFourInTheMorning(t *testing.T) {
	tokyo, _ := time.LoadLocation("Asia/Tokyo")
	st := Settings{loc: tokyo, dayStart: 4 * 60}
	for _, c := range []struct {
		at   string
		want string
	}{
		{"2026-11-28T06:00:00+09:00", "2026-11-28"},
		{"2026-11-28T23:59:00+09:00", "2026-11-28"},
		{"2026-11-29T00:30:00+09:00", "2026-11-28"}, // evening routine after midnight
		{"2026-11-29T03:59:00+09:00", "2026-11-28"},
		{"2026-11-29T04:00:00+09:00", "2026-11-29"},
		{"2026-11-28T20:00:00Z", "2026-11-29"}, // 05:00 on the 29th in Tokyo
	} {
		at, _ := time.Parse(time.RFC3339, c.at)
		if got := st.dayOf(at).Format(dayLayout); got != c.want {
			t.Errorf("%s: day %s, want %s", c.at, got, c.want)
		}
	}
}

func TestCurrentRoutine(t *testing.T) {
	st := Settings{loc: time.UTC, dayStart: 4 * 60}
	rs := []Routine{{ID: 1, startsAt: 4 * 60}, {ID: 2, startsAt: 15 * 60}}
	st.sortRoutines(rs)
	for _, c := range []struct {
		clock string
		want  int64
	}{
		{"04:00", 1}, {"06:00", 1}, {"14:59", 1}, {"15:00", 2}, {"23:00", 2}, {"01:00", 2}, {"03:59", 2},
	} {
		at, _ := time.Parse("15:04", c.clock)
		if got := st.current(rs, at); got != c.want {
			t.Errorf("at %s: routine %d, want %d", c.clock, got, c.want)
		}
	}
	// Before the first routine of the day starts, it's still the first.
	late := []Routine{{ID: 1, startsAt: 6 * 60}, {ID: 2, startsAt: 18 * 60}}
	at, _ := time.Parse("15:04", "05:00")
	if got := st.current(late, at); got != 1 {
		t.Errorf("before the first: %d", got)
	}
}

func TestParseClock(t *testing.T) {
	for s, want := range map[string]int{"00:00": 0, "06:30": 390, "23:59": 1439} {
		if got, ok := parseClock(s); !ok || got != want {
			t.Errorf("%s: %d %v", s, got, ok)
		}
	}
	for _, s := range []string{"", "6:30", "24:00", "12:60", "ab:cd", "-1:00", "06:30:00"} {
		if _, ok := parseClock(s); ok {
			t.Errorf("%q parsed", s)
		}
	}
}
