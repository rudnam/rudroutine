# Polish backlog

Behaviour fixes found while reviewing the web app (November 2026), saved
for after the visual redesign. Tick them off as they land.

## Today

- [x] A "›" next-day button when looking at an earlier day (today there is
      only "‹" and "Back to today").
- [x] Feedback when ticking: a small pop on the tick, a progress bar on the
      main card, and a "done" moment that feels like one. (Sky: the check
      draws itself, the meter fills, and finishing raises the sun.)
- [ ] Placeholder cards while loading, instead of "Loading…" and a layout jump.

## Routines

- [ ] Replace `confirm()` when deleting a routine (its buttons aren't
      translated) with a "Deleted · Undo" message; removing an item gets
      the same undo.
- [ ] After "Add a routine", focus the new routine's name with the text
      selected.
- [ ] Turning a reminder on defaults it to the routine's start time, not 09:00.
- [ ] Show that changes saved (they save on their own, with no sign of it).

## Layout

- [ ] Move day settings, the Claude connection and the account out of the
      Routines tab into a Settings section or tab.
- [x] The tab bar comment in `App.tsx` says it sits under the top bar on a
      computer, but the CSS keeps it at the bottom at every width: fix one.
      (Now in the top bar on a computer, floating at the bottom on a phone.)
- [x] Icons in the tab bar.
- [x] The History calendar is capped at 320px and looks small on a computer.
      (Now 380px.)

## Sky, still to do

- [ ] The native Android app's own screens (`android/core/designsystem`) still
      use the old cream and green; only its widgets are in the Sky look.
- [ ] The app icon (`web/public/icon*`, and Android's launcher icon) is the
      old green one.
