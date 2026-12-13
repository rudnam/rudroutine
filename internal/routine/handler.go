package routine

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/rudnam/rudroutine/internal/account"
	"github.com/rudnam/rudroutine/internal/db"
	"github.com/rudnam/rudroutine/internal/httpx"
)

const (
	maxNameLen = 60
	// maxNewItems is the most items a routine can be created with.
	maxNewItems = 50
	// EditableDays is how far back a day can still be changed.
	EditableDays = 30
	// MaxHistory is the most days a history covers.
	MaxHistory = 400
)

type Handler struct {
	store *Store
	now   func() time.Time
}

func NewHandler(st *Store) *Handler { return &Handler{store: st, now: time.Now} }

// Register adds the routes; requireUser guards them all.
func (h *Handler) Register(mux *http.ServeMux, requireUser func(http.Handler) http.Handler) {
	handle := func(pattern string, fn httpx.HandlerFunc) { mux.Handle(pattern, requireUser(fn)) }
	handle("GET /api/today", h.today)
	handle("PUT /api/checks", h.check)
	handle("PUT /api/days-off", h.dayOff)
	handle("GET /api/history", h.history)
	handle("GET /api/habits", h.habits)
	handle("GET /api/habits/{id}", h.habit)
	handle("GET /api/routines", h.routines)
	handle("POST /api/routines", h.createRoutine)
	handle("PUT /api/routines/{id}", h.updateRoutine)
	handle("DELETE /api/routines/{id}", h.deleteRoutine)
	handle("POST /api/routines/{id}/items", h.addItem)
	handle("PUT /api/routines/{id}/order", h.reorder)
	handle("PUT /api/items/{id}", h.renameItem)
	handle("DELETE /api/items/{id}", h.archiveItem)
	handle("POST /api/items/{id}/move", h.moveItem)
	handle("GET /api/settings", h.settings)
	handle("PUT /api/settings", h.updateSettings)
	handle("POST /api/sync", h.sync)
}

// settingsFor returns the user's settings, setting them up on first use
// with the time zone the client sends in X-Time-Zone.
func (h *Handler) settingsFor(r *http.Request) (Settings, error) {
	return h.store.Settings(r.Context(), account.UserFrom(r).ID, r.Header.Get("X-Time-Zone"), httpx.Language(r))
}

// ---------- Today ----------

// TodayResponse is a day's routines, and which one it's time for.
type TodayResponse struct {
	Day string `json:"day"`
	// Now is the user's clock time (HH:MM) when this was made.
	Now string `json:"now"`
	// CurrentRoutineID is the routine whose time it is (0 if there are none).
	CurrentRoutineID int64        `json:"current_routine_id"`
	Routines         []DayRoutine `json:"routines"`
	// Resting are the routines not on this day of the week (their
	// weekdays), with their items: the phone sets their reminders for the
	// days they're on, and shows them on such a day before it can ask.
	Resting []Routine `json:"resting"`
	// DayStartsAt and TimeZone are the user's settings, so a client (the
	// phone's widget) can tell when the day or the routine moves on.
	DayStartsAt string `json:"day_starts_at"`
	TimeZone    string `json:"time_zone"`
}

func (h *Handler) today(w http.ResponseWriter, r *http.Request) error {
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	now := h.now()
	day := st.dayOf(now)
	if q := r.URL.Query().Get("day"); q != "" {
		if day, err = h.editableDay(st, q); err != nil {
			return err
		}
	}
	out, err := h.store.DayView(r.Context(), account.UserFrom(r).ID, st, day, now)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, out)
	return nil
}

// DayView is a day's routines, with which one it's time for at now.
func (s *Store) DayView(ctx context.Context, userID int64, st Settings, day, now time.Time) (TodayResponse, error) {
	rs, resting, err := s.Day(ctx, userID, st, day)
	if err != nil {
		return TodayResponse{}, err
	}
	plain := make([]Routine, len(rs))
	for i, dr := range rs {
		plain[i] = dr.Routine
	}
	return TodayResponse{
		Day:              day.Format(dayLayout),
		Now:              now.In(st.loc).Format("15:04"),
		CurrentRoutineID: st.current(plain, now),
		Routines:         rs,
		Resting:          resting,
		DayStartsAt:      st.DayStartsAt,
		TimeZone:         st.TimeZone,
	}, nil
}

// ErrBadDay is a day that can't be changed: not today or one of the
// EditableDays before it.
var ErrBadDay = fmt.Errorf("day must be today or one of the last %d days", EditableDays)

// Today is the user's day at now.
func (st Settings) Today(now time.Time) time.Time { return st.dayOf(now) }

// EditableDay parses s (YYYY-MM-DD), a day that may still be changed:
// today, or up to EditableDays before it. Empty s is today.
func (st Settings) EditableDay(s string, now time.Time) (time.Time, error) {
	today := st.dayOf(now)
	if s == "" {
		return today, nil
	}
	d, err := time.Parse(dayLayout, s)
	if err != nil || d.After(today) || d.Before(today.AddDate(0, 0, -EditableDays)) {
		return d, ErrBadDay
	}
	return d, nil
}

// editableDay is EditableDay for a request.
func (h *Handler) editableDay(st Settings, s string) (time.Time, error) {
	d, err := st.EditableDay(s, h.now())
	if err != nil {
		return d, httpx.Errorf(http.StatusBadRequest, "%s", err.Error())
	}
	return d, nil
}

func (h *Handler) check(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		ItemID int64  `json:"item_id"`
		Day    string `json:"day"`
		Done   bool   `json:"done"`
	}
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	day, err := h.dayOrToday(st, in.Day)
	if err != nil {
		return err
	}
	if err := h.store.SetCheck(r.Context(), account.UserFrom(r).ID, in.ItemID, day, in.Done); errors.Is(err, db.ErrNotFound) {
		return httpx.Errorf(http.StatusNotFound, "no such item")
	} else if err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}

func (h *Handler) dayOff(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		RoutineID int64  `json:"routine_id"`
		Day       string `json:"day"`
		Off       bool   `json:"off"`
	}
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	day, err := h.dayOrToday(st, in.Day)
	if err != nil {
		return err
	}
	if err := h.store.SetOff(r.Context(), account.UserFrom(r).ID, in.RoutineID, day, in.Off); errors.Is(err, db.ErrNotFound) {
		return httpx.Errorf(http.StatusNotFound, "no such routine")
	} else if err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}

// dayOrToday is the editable day s, or today when s is empty.
func (h *Handler) dayOrToday(st Settings, s string) (time.Time, error) {
	return h.editableDay(st, s)
}

// ---------- History ----------

func (h *Handler) history(w http.ResponseWriter, r *http.Request) error {
	st, days, err := h.historyDays(r)
	if err != nil {
		return err
	}
	today := st.dayOf(h.now())
	hist, err := h.store.History(r.Context(), account.UserFrom(r).ID, st, today.AddDate(0, 0, 1-days), today, today)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, hist)
	return nil
}

// habits is History by habit (habits.go).
func (h *Handler) habits(w http.ResponseWriter, r *http.Request) error {
	st, days, err := h.historyDays(r)
	if err != nil {
		return err
	}
	today := st.dayOf(h.now())
	out, err := h.store.Habits(r.Context(), account.UserFrom(r).ID, st, today.AddDate(0, 0, 1-days), today, today)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, out)
	return nil
}

// habit is one habit's whole history (habits.go): {id} is the item it is now.
func (h *Handler) habit(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such habit")
	if err != nil {
		return err
	}
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	out, err := h.store.HabitHistory(r.Context(), account.UserFrom(r).ID, st, id, st.dayOf(h.now()))
	if errors.Is(err, db.ErrNotFound) {
		return httpx.Errorf(http.StatusNotFound, "no such habit")
	}
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, out)
	return nil
}

// historyDays reads ?days= (35 by default), with the user's settings.
func (h *Handler) historyDays(r *http.Request) (Settings, int, error) {
	st, err := h.settingsFor(r)
	if err != nil {
		return st, 0, err
	}
	days := 35
	if q := r.URL.Query().Get("days"); q != "" {
		if days, err = strconv.Atoi(q); err != nil || days < 1 || days > MaxHistory {
			return st, 0, httpx.Errorf(http.StatusBadRequest, "days must be 1 to %d", MaxHistory)
		}
	}
	return st, days, nil
}

// ---------- Routines and items ----------

func (h *Handler) routines(w http.ResponseWriter, r *http.Request) error {
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	rs, err := h.store.Routines(r.Context(), account.UserFrom(r).ID, st)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, rs)
	return nil
}

type routineInput struct {
	Name     string  `json:"name"`
	StartsAt string  `json:"starts_at"`
	NudgeAt  *string `json:"nudge_at"`
	// Weekdays, 1 (Monday) to 7 (Sunday): left out, every day for a new
	// routine and unchanged for an existing one (older apps don't send it).
	Weekdays *[]int `json:"weekdays"`
}

// weekdays is the mask asked for, or nil when it was left out.
func (in routineInput) weekdays() (*int, error) {
	if in.Weekdays == nil {
		return nil, nil
	}
	mask, err := WeekdayMask(*in.Weekdays)
	if err != nil {
		return nil, httpx.Errorf(http.StatusBadRequest, "%s", err.Error())
	}
	return &mask, nil
}

// parse reads the routine asked for. Any nudge_at turns the reminder on: it's
// at the routine's start, whatever time is sent (older apps send their own).
func (in routineInput) parse() (name string, startsAt int, remind bool, err error) {
	if name, err = cleanName(in.Name); err != nil {
		return
	}
	var ok bool
	if startsAt, ok = parseClock(in.StartsAt); !ok {
		err = httpx.Errorf(http.StatusBadRequest, "starts_at must be a time, HH:MM")
		return
	}
	if in.NudgeAt != nil && *in.NudgeAt != "" {
		if _, ok := parseClock(*in.NudgeAt); !ok {
			err = httpx.Errorf(http.StatusBadRequest, "nudge_at must be a time, HH:MM, or null")
			return
		}
		remind = true
	}
	return
}

// createInput is routineInput with the new routine's first items, if any.
type createInput struct {
	routineInput
	Items []string `json:"items"`
}

func (h *Handler) createRoutine(w http.ResponseWriter, r *http.Request) error {
	var in createInput
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	name, startsAt, remind, err := in.parse()
	if err != nil {
		return err
	}
	days, err := in.weekdays()
	if err != nil {
		return err
	}
	mask := AllWeekdays
	if days != nil {
		mask = *days
	}
	if len(in.Items) > maxNewItems {
		return httpx.Errorf(http.StatusBadRequest, "a new routine can have up to %d items", maxNewItems)
	}
	items := make([]string, len(in.Items))
	for i, n := range in.Items {
		if items[i], err = cleanName(n); err != nil {
			return err
		}
	}
	if _, err := h.settingsFor(r); err != nil {
		return err
	}
	id, made, err := h.store.CreateRoutine(r.Context(), account.UserFrom(r).ID, name, startsAt, remind, mask, items)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusCreated, Routine{ID: id, Name: name, StartsAt: clock(startsAt), NudgeAt: nudgeAt(startsAt, remind), Weekdays: weekdayList(mask), Items: made})
	return nil
}

func (h *Handler) updateRoutine(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such routine")
	if err != nil {
		return err
	}
	var in routineInput
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	name, startsAt, remind, err := in.parse()
	if err != nil {
		return err
	}
	days, err := in.weekdays()
	if err != nil {
		return err
	}
	return noContent(w, h.store.UpdateRoutine(r.Context(), account.UserFrom(r).ID, id, name, startsAt, remind, days), "no such routine")
}

func (h *Handler) deleteRoutine(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such routine")
	if err != nil {
		return err
	}
	return noContent(w, h.store.DeleteRoutine(r.Context(), account.UserFrom(r).ID, id), "no such routine")
}

func (h *Handler) addItem(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such routine")
	if err != nil {
		return err
	}
	var in struct {
		Name string `json:"name"`
	}
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	name, err := cleanName(in.Name)
	if err != nil {
		return err
	}
	it, err := h.store.AddItem(r.Context(), account.UserFrom(r).ID, id, name)
	if errors.Is(err, db.ErrNotFound) {
		return httpx.Errorf(http.StatusNotFound, "no such routine")
	}
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusCreated, it)
	return nil
}

func (h *Handler) reorder(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such routine")
	if err != nil {
		return err
	}
	var in struct {
		ItemIDs []int64 `json:"item_ids"`
	}
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	err = h.store.ReorderItems(r.Context(), account.UserFrom(r).ID, id, in.ItemIDs)
	if errors.Is(err, ErrItemsChanged) {
		return httpx.Errorf(http.StatusConflict, "the routine's items have changed; reload and try again")
	}
	return noContent(w, err, "no such routine")
}

func (h *Handler) renameItem(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such item")
	if err != nil {
		return err
	}
	var in struct {
		Name string `json:"name"`
	}
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	name, err := cleanName(in.Name)
	if err != nil {
		return err
	}
	return noContent(w, h.store.RenameItem(r.Context(), account.UserFrom(r).ID, id, name), "no such item")
}

func (h *Handler) archiveItem(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such item")
	if err != nil {
		return err
	}
	return noContent(w, h.store.ArchiveItem(r.Context(), account.UserFrom(r).ID, id), "no such item")
}

// moveItem moves an item to another routine, at its end; History keeps it
// as one habit. It answers with the item there (a new id).
func (h *Handler) moveItem(w http.ResponseWriter, r *http.Request) error {
	id, err := pathID(r, "no such item")
	if err != nil {
		return err
	}
	var in struct {
		RoutineID int64 `json:"routine_id"`
	}
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	it, err := h.store.MoveItem(r.Context(), account.UserFrom(r).ID, id, in.RoutineID, st.dayOf(h.now()))
	switch {
	case errors.Is(err, db.ErrNotFound):
		return httpx.Errorf(http.StatusNotFound, "no such item")
	case errors.Is(err, ErrNoSuchRoutine):
		return httpx.Errorf(http.StatusBadRequest, "no such routine")
	case err != nil:
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, it)
	return nil
}

// ---------- Settings ----------

func (h *Handler) settings(w http.ResponseWriter, r *http.Request) error {
	st, err := h.settingsFor(r)
	if err != nil {
		return err
	}
	httpx.WriteJSON(w, http.StatusOK, st)
	return nil
}

func (h *Handler) updateSettings(w http.ResponseWriter, r *http.Request) error {
	var in Settings
	if err := httpx.ReadJSON(w, r, httpx.MaxBody, &in); err != nil {
		return err
	}
	if _, err := time.LoadLocation(in.TimeZone); err != nil || in.TimeZone == "" || in.TimeZone == "Local" {
		return httpx.Errorf(http.StatusBadRequest, "time_zone must be a time zone name, such as Asia/Tokyo")
	}
	start, ok := parseClock(in.DayStartsAt)
	if !ok || start > 12*60 {
		return httpx.Errorf(http.StatusBadRequest, "day_starts_at must be a time from 00:00 to 12:00")
	}
	if _, err := h.settingsFor(r); err != nil {
		return err
	}
	if err := h.store.UpdateSettings(r.Context(), account.UserFrom(r).ID, in.TimeZone, start); err != nil {
		return err
	}
	return h.settings(w, r)
}

// ---------- helpers ----------

func cleanName(s string) (string, error) {
	s = strings.TrimSpace(s)
	if s == "" || utf8.RuneCountInString(s) > maxNameLen {
		return "", httpx.Errorf(http.StatusBadRequest, "a name must be 1 to %d characters", maxNameLen)
	}
	return s, nil
}

func pathID(r *http.Request, notFound string) (int64, error) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil || id <= 0 {
		return 0, httpx.Errorf(http.StatusNotFound, "%s", notFound)
	}
	return id, nil
}

func noContent(w http.ResponseWriter, err error, notFound string) error {
	if errors.Is(err, db.ErrNotFound) {
		return httpx.Errorf(http.StatusNotFound, "%s", notFound)
	}
	if err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}

// nudgeAt is a routine's nudge_at: its start when it reminds, else null.
func nudgeAt(startsAt int, remind bool) *string {
	if !remind {
		return nil
	}
	s := clock(startsAt)
	return &s
}
