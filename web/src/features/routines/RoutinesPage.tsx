// Routines: each one a row that opens into its editor (what's in it, when it
// shows, which days, the reminder), and the way to make another. Taking an
// item or a routine out can be undone for a few seconds.
import { useEffect, useState } from 'react';
import { api, cached, errorMessage, type Item, type Routine } from '../../api';
import { Icon } from '../../components/Icon';
import { t } from '../../i18n';
import { NewRoutine } from './NewRoutine';
import { RoutineEditor } from './RoutineEditor';
import { useLinger, useUndo } from './undo';

/** Near the server's order (by start time) until the list is fetched again: the server's goes by the user's day. */
function sorted(rs: Routine[]): Routine[] {
  return [...rs].sort((a, b) => a.starts_at.localeCompare(b.starts_at) || a.id - b.id);
}

export function RoutinesPage({ startNew = false }: { startNew?: boolean }) {
  const [routines, setRoutines] = useState<Routine[] | null>(cached.routines);
  const [error, setError] = useState('');
  // Today's "Make a routine" opens the form (#/routines?new); with no routines, it's always open.
  const [adding, setAdding] = useState(startNew);
  // Which routines are open for editing; the one just made opens, scrolled to and lit up once.
  const [open, setOpen] = useState<Set<number>>(() => new Set());
  const [made, setMade] = useState<number | null>(null);
  const undo = useUndo((err) => {
    setError(errorMessage(err));
    load();
  });
  const toast = useLinger(undo.shown);

  useEffect(() => {
    // A reload shouldn't open the form again.
    if (startNew) history.replaceState(null, '', '#/routines');
  }, [startNew]);

  async function load() {
    try {
      setRoutines(await api.routines());
    } catch (err) {
      setError(errorMessage(err));
    }
  }
  useEffect(() => {
    load();
  }, []);

  /** Runs a change (after any waiting removal); on failure shows why and reloads what's true. */
  async function run(change: () => Promise<unknown>, reload = false) {
    setError('');
    await undo.flush();
    try {
      await change();
      if (reload) await load();
    } catch (err) {
      setError(errorMessage(err));
      await load();
    }
  }

  const update = (id: number, change: (r: Routine) => Routine) =>
    setRoutines((prev) => prev?.map((x) => (x.id === id ? change(x) : x)) ?? null);

  function removeItem(routine: Routine, item: Item, index: number) {
    update(routine.id, (r) => ({ ...r, items: r.items.filter((x) => x.id !== item.id) }));
    undo.offer({
      message: t('Removed {item}', { item: item.name }),
      commit: () => api.removeItem(item.id),
      undo: () =>
        update(routine.id, (r) => {
          const items = [...r.items];
          items.splice(Math.min(index, items.length), 0, item);
          return { ...r, items };
        }),
    });
  }

  /** Moves an item to the end of another routine (History keeps it as one habit). */
  function moveItem(routine: Routine, item: Item, to: number) {
    update(routine.id, (r) => ({ ...r, items: r.items.filter((x) => x.id !== item.id) }));
    run(async () => {
      const moved = await api.moveItem(item.id, to);
      update(to, (r) => ({ ...r, items: [...r.items, moved] }));
    });
  }

  function deleteRoutine(routine: Routine) {
    setRoutines((prev) => prev?.filter((x) => x.id !== routine.id) ?? null);
    undo.offer({
      message: t('Deleted {routine}', { routine: routine.name }),
      commit: () => api.deleteRoutine(routine.id),
      undo: () => {
        setRoutines((prev) => sorted([...(prev ?? []), routine]));
        load(); // back in its place in the day, which the server knows (a day starts at 04:00)
      },
    });
  }

  function toggle(id: number) {
    setOpen((prev) => {
      const next = new Set(prev);
      if (!next.delete(id)) next.add(id);
      return next;
    });
  }

  if (!routines) {
    return error ? <p role="alert" className="error">{error}</p> : <p className="muted">{t('Loading…')}</p>;
  }
  return (
    <section className="stack">
      <h1>{t('Routines')}</h1>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {routines.map((r) => (
        <RoutineEditor
          key={r.id}
          routine={r}
          open={open.has(r.id)}
          onToggle={() => toggle(r.id)}
          run={run}
          onChange={(next) => update(r.id, () => next)}
          onDelete={() => deleteRoutine(r)}
          onRemoveItem={(item, index) => removeItem(r, item, index)}
          others={routines.filter((x) => x.id !== r.id)}
          onMoveItem={(item, to) => moveItem(r, item, to)}
          justMade={r.id === made}
        />
      ))}
      {adding || routines.length === 0 ? (
        <NewRoutine
          canCancel={routines.length > 0}
          onCancel={() => setAdding(false)}
          onMade={(r) => {
            setRoutines((prev) => sorted([...(prev ?? []), r]));
            load(); // in the server's order: the day's, from when it starts
            setOpen((prev) => new Set(prev).add(r.id));
            setMade(r.id);
            setAdding(false);
          }}
        />
      ) : (
        <button type="button" className="add-routine" onClick={() => setAdding(true)}>
          <Icon name="plus" />
          {t('Add a routine')}
        </button>
      )}
      {toast.item && (
        <div className={`toast${toast.leaving ? ' leaving' : ''}`} role="status" aria-hidden={toast.leaving || undefined}>
          <span className="grow">{toast.item.message}</span>
          <button type="button" className="link" onClick={undo.undo} tabIndex={toast.leaving ? -1 : undefined}>
            {t('Undo')}
          </button>
        </div>
      )}
    </section>
  );
}
