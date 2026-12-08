package mcp

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/rudnam/rudroutine/internal/db"
	"github.com/rudnam/rudroutine/internal/httpx"
	"github.com/rudnam/rudroutine/internal/routine"
)

// call is one tool call by a signed-in user.
type call struct {
	r      *http.Request
	h      *Handler
	userID int64
}

// settings are the user's day settings (setting them up on first use).
func (c *call) settings() (routine.Settings, error) {
	return c.h.routines.Settings(c.r.Context(), c.userID, "", httpx.Language(c.r))
}

// day reads an optional day argument: today, or one of the days before it
// that can still be changed.
func (c *call) day(st routine.Settings, s string) (time.Time, error) {
	d, err := st.EditableDay(s, time.Now())
	if errors.Is(err, routine.ErrBadDay) {
		return d, toolErrorf("%v (as YYYY-MM-DD)", err)
	}
	return d, err
}

// toolError is a problem the model should see and can fix, e.g. a bad
// argument; other errors are logged and reported as internal.
type toolError struct{ msg string }

func (e *toolError) Error() string { return e.msg }

func toolErrorf(format string, args ...any) error { return &toolError{fmt.Sprintf(format, args...)} }

// notFound turns db.ErrNotFound into a tool error.
func notFound(err error, what string) error {
	if errors.Is(err, db.ErrNotFound) {
		return toolErrorf("no such %s", what)
	}
	return err
}

var errBadID = errors.New("bad id")

func parseID(s string) (int64, error) {
	id, err := strconv.ParseInt(s, 10, 64)
	if err != nil || id <= 0 {
		return 0, errBadID
	}
	return id, nil
}

type tool struct {
	Name        string         `json:"name"`
	Title       string         `json:"title"`
	Description string         `json:"description"`
	InputSchema map[string]any `json:"inputSchema"`
	Annotations map[string]any `json:"annotations"`
	run         func(c *call, args json.RawMessage) (any, error)
}

// decode reads a tool's arguments into dst.
func decode(args json.RawMessage, dst any) error {
	if err := json.Unmarshal(args, dst); err != nil {
		return toolErrorf("bad arguments: %v", err)
	}
	return nil
}

func object(props map[string]any, required ...string) map[string]any {
	s := map[string]any{"type": "object", "properties": props, "additionalProperties": false}
	if len(required) > 0 {
		s["required"] = required
	}
	return s
}

func name(s string) (string, error) {
	s = strings.TrimSpace(s)
	if s == "" || utf8.RuneCountInString(s) > 60 {
		return "", toolErrorf("a name must be 1 to 60 characters")
	}
	return s, nil
}

func weekdaysArg(days []int) (int, error) {
	mask, err := routine.WeekdayMask(days)
	if err != nil {
		return 0, toolErrorf("%s", err.Error())
	}
	return mask, nil
}

func clockArg(s, what string) (int, error) {
	m, ok := routine.ParseClock(s)
	if !ok {
		return 0, toolErrorf("%s must be a time of day, HH:MM", what)
	}
	return m, nil
}

var (
	readOnly    = map[string]any{"readOnlyHint": true, "openWorldHint": false}
	changes     = map[string]any{"readOnlyHint": false, "destructiveHint": false, "idempotentHint": true, "openWorldHint": false}
	destructive = map[string]any{"readOnlyHint": false, "destructiveHint": true, "idempotentHint": true, "openWorldHint": false}
	dayArg      = map[string]any{"type": "string", "description": fmt.Sprintf("A day, YYYY-MM-DD: today (the default) or one of the %d days before.", routine.EditableDays)}
	clockSchema = func(desc string) map[string]any {
		return map[string]any{"type": "string", "pattern": `^\d\d:\d\d$`, "description": desc + " HH:MM, 24-hour, in the user's time zone."}
	}
)

var toolList = []*tool{
	{
		Name:  "get_today",
		Title: "Today's routines",
		Description: "The user's routines on a day (today by default), in the order the day goes through them, each with its items and whether each is done, " +
			"whether the routine is set aside for the day (off), and which routine it's time for now (current_routine_id). Days start at the user's day_starts_at, not midnight.",
		InputSchema: object(map[string]any{"day": dayArg}),
		Annotations: readOnly,
		run:         getToday,
	},
	{
		Name:  "get_history",
		Title: "How the routines went",
		Description: "For each routine, every day (oldest first) with how many items were done of how many and whether it was set aside, " +
			"and the items missed most on past days that weren't set aside. History starts the day the user started.",
		InputSchema: object(map[string]any{"days": map[string]any{"type": "integer", "minimum": 1, "maximum": routine.MaxHistory, "description": "How many days back, including today (default 35)."}}),
		Annotations: readOnly,
		run:         getHistory,
	},
	{
		Name:        "set_items_done",
		Title:       "Tick items",
		Description: "Marks items done (or not done) on a day, today by default. Item IDs come from get_today. Only when the user says they did them.",
		InputSchema: object(map[string]any{
			"item_ids": map[string]any{"type": "array", "items": map[string]any{"type": "integer"}, "minItems": 1, "maxItems": 50},
			"done":     map[string]any{"type": "boolean", "description": "true to tick, false to untick (default true)."},
			"day":      dayArg,
		}, "item_ids"),
		Annotations: changes,
		run:         setItemsDone,
	},
	{
		Name:        "set_not_today",
		Title:       "Set a routine aside for a day",
		Description: "\"Not today\": sets a routine aside for a day (travelling, ill), so the day doesn't count as missed and the phone doesn't remind. off=false takes it back.",
		InputSchema: object(map[string]any{
			"routine_id": map[string]any{"type": "integer"},
			"off":        map[string]any{"type": "boolean", "description": "true to set aside (default), false to take back."},
			"day":        dayArg,
		}, "routine_id"),
		Annotations: changes,
		run:         setNotToday,
	},
	{
		Name:        "create_routine",
		Title:       "Create a routine",
		Description: "Adds a routine with items. starts_at is when the app starts opening to it; nudge_at is when the phone reminds the user once if it isn't done (omit for no reminder).",
		InputSchema: object(map[string]any{
			"name":      map[string]any{"type": "string", "maxLength": 60},
			"starts_at": clockSchema("When it becomes the routine the app opens to."),
			"nudge_at":  clockSchema("When the phone reminds, if it isn't done. Omit for no reminder."),
			"items":     map[string]any{"type": "array", "items": map[string]any{"type": "string", "maxLength": 60}, "maxItems": 30},
			"weekdays":  weekdaysSchema,
		}, "name", "starts_at"),
		Annotations: map[string]any{"readOnlyHint": false, "destructiveHint": false, "idempotentHint": false, "openWorldHint": false},
		run:         createRoutine,
	},
	{
		Name:        "update_routine",
		Title:       "Change a routine",
		Description: "Renames a routine or changes when it starts, reminds, or which days of the week it's on. Give only what changes; nudge_at \"\" turns the reminder off.",
		InputSchema: object(map[string]any{
			"routine_id": map[string]any{"type": "integer"},
			"name":       map[string]any{"type": "string", "maxLength": 60},
			"starts_at":  clockSchema("When it becomes the routine the app opens to."),
			"nudge_at":   map[string]any{"type": "string", "description": "HH:MM for the reminder, or \"\" for none."},
			"weekdays":   weekdaysSchema,
		}, "routine_id"),
		Annotations: changes,
		run:         updateRoutine,
	},
	{
		Name:        "add_item",
		Title:       "Add an item",
		Description: "Adds an item at the end of a routine.",
		InputSchema: object(map[string]any{"routine_id": map[string]any{"type": "integer"}, "name": map[string]any{"type": "string", "maxLength": 60}}, "routine_id", "name"),
		Annotations: map[string]any{"readOnlyHint": false, "destructiveHint": false, "idempotentHint": false, "openWorldHint": false},
		run:         addItem,
	},
	{
		Name:        "rename_item",
		Title:       "Rename an item",
		Description: "Renames an item. Its history stays.",
		InputSchema: object(map[string]any{"item_id": map[string]any{"type": "integer"}, "name": map[string]any{"type": "string", "maxLength": 60}}, "item_id", "name"),
		Annotations: changes,
		run:         renameItem,
	},
	{
		Name:  "reorder_items",
		Title: "Reorder a routine's items",
		Description: "Puts a routine's items in a new order. item_ids must be all of the routine's current items (from get_today), in the order they should go. " +
			"Routines themselves are ordered by starts_at: to move a routine earlier or later in the day, change its starts_at with update_routine.",
		InputSchema: object(map[string]any{
			"routine_id": map[string]any{"type": "integer"},
			"item_ids":   map[string]any{"type": "array", "items": map[string]any{"type": "integer"}, "minItems": 1, "maxItems": 200},
		}, "routine_id", "item_ids"),
		Annotations: changes,
		run:         reorderItems,
	},
	{
		Name:        "remove_item",
		Title:       "Remove an item",
		Description: "Takes an item out of its routine from today on. Past days keep it. Ask the user first.",
		InputSchema: object(map[string]any{"item_id": map[string]any{"type": "integer"}}, "item_id"),
		Annotations: destructive,
		run:         removeItem,
	},
}

func (t *tool) readOnly() bool {
	ro, _ := t.Annotations["readOnlyHint"].(bool)
	return ro
}

// readTools is what a read-only connection sees.
var readTools = func() []*tool {
	var out []*tool
	for _, t := range toolList {
		if t.readOnly() {
			out = append(out, t)
		}
	}
	return out
}()

var tools = func() map[string]*tool {
	m := map[string]*tool{}
	for _, t := range toolList {
		m[t.Name] = t
	}
	return m
}()

// weekdaysSchema is the days of the week a routine is on.
var weekdaysSchema = map[string]any{
	"type": "array", "minItems": 1, "maxItems": 7,
	"items":       map[string]any{"type": "integer", "minimum": 1, "maximum": 7},
	"description": "The days of the week it's on: 1 (Monday) to 7 (Sunday). Omit for every day (or, when changing, to leave them as they are).",
}

// ---------- The tools ----------

func getToday(c *call, args json.RawMessage) (any, error) {
	var in struct {
		Day string `json:"day"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	day, err := c.day(st, in.Day)
	if err != nil {
		return nil, err
	}
	out, err := c.h.routines.DayView(c.r.Context(), c.userID, st, day, time.Now())
	if err != nil {
		return nil, err
	}
	return map[string]any{"settings": st, "today": out}, nil
}

func getHistory(c *call, args json.RawMessage) (any, error) {
	in := struct {
		Days int `json:"days"`
	}{Days: 35}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	if in.Days < 1 || in.Days > routine.MaxHistory {
		return nil, toolErrorf("days must be 1 to %d", routine.MaxHistory)
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	today := st.Today(time.Now())
	return c.h.routines.History(c.r.Context(), c.userID, st, today.AddDate(0, 0, 1-in.Days), today, today)
}

func setItemsDone(c *call, args json.RawMessage) (any, error) {
	in := struct {
		ItemIDs []int64 `json:"item_ids"`
		Done    bool    `json:"done"`
		Day     string  `json:"day"`
	}{Done: true}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	if len(in.ItemIDs) == 0 || len(in.ItemIDs) > 50 {
		return nil, toolErrorf("give 1 to 50 item_ids")
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	day, err := c.day(st, in.Day)
	if err != nil {
		return nil, err
	}
	for _, id := range in.ItemIDs {
		if err := c.h.routines.SetCheck(c.r.Context(), c.userID, id, day, in.Done); err != nil {
			return nil, notFound(err, fmt.Sprintf("item: %d", id))
		}
	}
	return c.h.routines.DayView(c.r.Context(), c.userID, st, day, time.Now())
}

func setNotToday(c *call, args json.RawMessage) (any, error) {
	in := struct {
		RoutineID int64  `json:"routine_id"`
		Off       bool   `json:"off"`
		Day       string `json:"day"`
	}{Off: true}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	day, err := c.day(st, in.Day)
	if err != nil {
		return nil, err
	}
	if err := c.h.routines.SetOff(c.r.Context(), c.userID, in.RoutineID, day, in.Off); err != nil {
		return nil, notFound(err, "routine")
	}
	return c.h.routines.DayView(c.r.Context(), c.userID, st, day, time.Now())
}

func createRoutine(c *call, args json.RawMessage) (any, error) {
	var in struct {
		Name     string   `json:"name"`
		StartsAt string   `json:"starts_at"`
		NudgeAt  string   `json:"nudge_at"`
		Items    []string `json:"items"`
		Weekdays []int    `json:"weekdays"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	n, err := name(in.Name)
	if err != nil {
		return nil, err
	}
	start, err := clockArg(in.StartsAt, "starts_at")
	if err != nil {
		return nil, err
	}
	var nudge *int
	if in.NudgeAt != "" {
		m, err := clockArg(in.NudgeAt, "nudge_at")
		if err != nil {
			return nil, err
		}
		nudge = &m
	}
	items := make([]string, 0, len(in.Items))
	for _, it := range in.Items {
		s, err := name(it)
		if err != nil {
			return nil, err
		}
		items = append(items, s)
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	ctx := c.r.Context()
	mask := routine.AllWeekdays
	if in.Weekdays != nil {
		if mask, err = weekdaysArg(in.Weekdays); err != nil {
			return nil, err
		}
	}
	id, _, err := c.h.routines.CreateRoutine(ctx, c.userID, n, start, nudge, mask, items)
	if err != nil {
		return nil, err
	}
	return routineByID(c, st, id)
}

func updateRoutine(c *call, args json.RawMessage) (any, error) {
	var in struct {
		RoutineID int64   `json:"routine_id"`
		Name      *string `json:"name"`
		StartsAt  *string `json:"starts_at"`
		NudgeAt   *string `json:"nudge_at"`
		Weekdays  []int   `json:"weekdays"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	var days *int
	if in.Weekdays != nil {
		mask, err := weekdaysArg(in.Weekdays)
		if err != nil {
			return nil, err
		}
		days = &mask
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	r, err := routineByID(c, st, in.RoutineID)
	if err != nil {
		return nil, err
	}
	n := r.Name
	if in.Name != nil {
		if n, err = name(*in.Name); err != nil {
			return nil, err
		}
	}
	start, _ := routine.ParseClock(r.StartsAt)
	if in.StartsAt != nil {
		if start, err = clockArg(*in.StartsAt, "starts_at"); err != nil {
			return nil, err
		}
	}
	var nudge *int
	if r.NudgeAt != nil {
		m, _ := routine.ParseClock(*r.NudgeAt)
		nudge = &m
	}
	if in.NudgeAt != nil {
		nudge = nil
		if *in.NudgeAt != "" {
			m, err := clockArg(*in.NudgeAt, "nudge_at")
			if err != nil {
				return nil, err
			}
			nudge = &m
		}
	}
	if err := c.h.routines.UpdateRoutine(c.r.Context(), c.userID, r.ID, n, start, nudge, days); err != nil {
		return nil, notFound(err, "routine")
	}
	return routineByID(c, st, r.ID)
}

func addItem(c *call, args json.RawMessage) (any, error) {
	var in struct {
		RoutineID int64  `json:"routine_id"`
		Name      string `json:"name"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	n, err := name(in.Name)
	if err != nil {
		return nil, err
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	if _, err := c.h.routines.AddItem(c.r.Context(), c.userID, in.RoutineID, n); err != nil {
		return nil, notFound(err, "routine")
	}
	return routineByID(c, st, in.RoutineID)
}

func renameItem(c *call, args json.RawMessage) (any, error) {
	var in struct {
		ItemID int64  `json:"item_id"`
		Name   string `json:"name"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	n, err := name(in.Name)
	if err != nil {
		return nil, err
	}
	if err := c.h.routines.RenameItem(c.r.Context(), c.userID, in.ItemID, n); err != nil {
		return nil, notFound(err, "item")
	}
	return map[string]any{"item_id": in.ItemID, "name": n}, nil
}

func reorderItems(c *call, args json.RawMessage) (any, error) {
	var in struct {
		RoutineID int64   `json:"routine_id"`
		ItemIDs   []int64 `json:"item_ids"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	if len(in.ItemIDs) == 0 {
		return nil, toolErrorf("give the routine's item_ids in their new order")
	}
	st, err := c.settings()
	if err != nil {
		return nil, err
	}
	err = c.h.routines.ReorderItems(c.r.Context(), c.userID, in.RoutineID, in.ItemIDs)
	if errors.Is(err, routine.ErrItemsChanged) {
		return nil, toolErrorf("item_ids must be exactly the routine's current items, each once; read them again with get_today")
	}
	if err != nil {
		return nil, notFound(err, "routine")
	}
	return routineByID(c, st, in.RoutineID)
}

func removeItem(c *call, args json.RawMessage) (any, error) {
	var in struct {
		ItemID int64 `json:"item_id"`
	}
	if err := decode(args, &in); err != nil {
		return nil, err
	}
	if err := c.h.routines.ArchiveItem(c.r.Context(), c.userID, in.ItemID); err != nil {
		return nil, notFound(err, "item")
	}
	return map[string]any{"removed_item_id": in.ItemID}, nil
}

// routineByID is one of the user's routines, with its items.
func routineByID(c *call, st routine.Settings, id int64) (routine.Routine, error) {
	rs, err := c.h.routines.Routines(c.r.Context(), c.userID, st)
	if err != nil {
		return routine.Routine{}, err
	}
	for _, r := range rs {
		if r.ID == id {
			return r, nil
		}
	}
	return routine.Routine{}, toolErrorf("no such routine")
}
