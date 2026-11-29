package routine

import (
	"fmt"
	"sort"
	"strconv"
	"time"
)

// A day is the user's day, written YYYY-MM-DD. It starts at day_starts_at
// (04:00 by default) in the user's time zone, not at midnight, so an evening
// routine done at 00:30 still counts for the evening before.
const dayLayout = "2006-01-02"

// Settings are a user's settings for days and time.
type Settings struct {
	TimeZone string `json:"time_zone"`
	// DayStartsAt is when a new day starts, HH:MM (00:00 to 12:00).
	DayStartsAt string `json:"day_starts_at"`

	loc      *time.Location
	dayStart int       // minutes after midnight
	since    time.Time // the day the user started
}

// clock is a time of day, in minutes after midnight.
func clock(minutes int) string { return fmt.Sprintf("%02d:%02d", minutes/60, minutes%60) }

// ParseClock reads a time of day, HH:MM, as minutes after midnight.
func ParseClock(s string) (int, bool) { return parseClock(s) }

// parseClock reads HH:MM.
func parseClock(s string) (int, bool) {
	if len(s) != 5 || s[2] != ':' {
		return 0, false
	}
	h, err1 := strconv.Atoi(s[:2])
	m, err2 := strconv.Atoi(s[3:])
	if err1 != nil || err2 != nil || h < 0 || h > 23 || m < 0 || m > 59 {
		return 0, false
	}
	return h*60 + m, true
}

// dayOf is the user's day that t falls in.
func (s Settings) dayOf(t time.Time) time.Time {
	local := t.In(s.loc).Add(-time.Duration(s.dayStart) * time.Minute)
	return time.Date(local.Year(), local.Month(), local.Day(), 0, 0, 0, 0, time.UTC)
}

// minuteOfDay is how far into the user's day t is, in minutes from the
// day's start (so 0 is day_starts_at, not midnight).
func (s Settings) minuteOfDay(t time.Time) int {
	local := t.In(s.loc)
	m := local.Hour()*60 + local.Minute()
	return (m - s.dayStart + 1440) % 1440
}

// sinceDayStart turns a clock time into minutes from the day's start.
func (s Settings) sinceDayStart(clockMinutes int) int {
	return (clockMinutes - s.dayStart + 1440) % 1440
}

// sortRoutines puts routines in the order the day goes through them.
func (s Settings) sortRoutines(rs []Routine) {
	sort.SliceStable(rs, func(i, j int) bool {
		return s.sinceDayStart(rs[i].startsAt) < s.sinceDayStart(rs[j].startsAt)
	})
}

// current is the routine whose time it is at t: the last one to have
// started. Before the first one starts, it's the first.
func (s Settings) current(rs []Routine, t time.Time) int64 {
	if len(rs) == 0 {
		return 0
	}
	now := s.minuteOfDay(t)
	id := rs[0].ID
	for _, r := range rs {
		if s.sinceDayStart(r.startsAt) <= now {
			id = r.ID
		}
	}
	return id
}

// AllWeekdays is every day of the week as a weekday mask: bit 0 is Monday,
// bit 6 Sunday.
const AllWeekdays = 0x7f

// weekdayBit is a day's bit in a weekday mask.
func weekdayBit(day time.Time) int { return 1 << ((int(day.Weekday()) + 6) % 7) }

// onDay says whether a routine is on a day of the week.
func (r Routine) onDay(day time.Time) bool { return r.weekdays&weekdayBit(day) != 0 }

// weekdayList is a mask's days as ISO numbers, 1 (Monday) to 7 (Sunday).
func weekdayList(mask int) []int {
	out := []int{}
	for i := 0; i < 7; i++ {
		if mask&(1<<i) != 0 {
			out = append(out, i+1)
		}
	}
	return out
}

// WeekdayMask reads ISO day numbers, 1 (Monday) to 7 (Sunday), as a mask.
func WeekdayMask(days []int) (int, error) {
	mask := 0
	for _, d := range days {
		if d < 1 || d > 7 {
			return 0, fmt.Errorf("weekdays must be numbers from 1 (Monday) to 7 (Sunday)")
		}
		mask |= 1 << (d - 1)
	}
	if mask == 0 {
		return 0, fmt.Errorf("a routine needs at least one day of the week")
	}
	return mask, nil
}
