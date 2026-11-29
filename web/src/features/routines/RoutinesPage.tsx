// Routines: what's in each one, when it starts, and when the phone reminds
// you. Changes save as you make them; there's no Save button.
import { useEffect, useRef, useState, type ClipboardEvent, type CSSProperties, type FormEvent, type KeyboardEvent } from 'react';
import { api, cached, errorMessage, type Me, type Routine, type Settings } from '../../api';
import { Icon } from '../../components/Icon';
import { t } from '../../i18n';
import { setTheme, theme, type Theme } from '../../theme';
import { ClaudeSettings } from '../claude/ClaudeSettings';
import { useReorder } from './reorder';

export function RoutinesPage({ me, onDeleted, startNew = false }: { me: Me; onDeleted: () => void; startNew?: boolean }) {
  const demo = me.demo;
  const [routines, setRoutines] = useState<Routine[] | null>(cached.routines);
  const [error, setError] = useState('');
  // Today's "Make a routine" opens the form (#/routines?new); with no routines, it's always open.
  const [adding, setAdding] = useState(startNew);
  // The routine just made, scrolled to and lit up once.
  const [made, setMade] = useState<number | null>(null);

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

  /** Runs a change; on failure shows why and reloads what's true. */
  async function run(change: () => Promise<unknown>, reload = false) {
    setError('');
    try {
      await change();
      if (reload) await load();
    } catch (err) {
      setError(errorMessage(err));
      await load();
    }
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
          run={run}
          onChange={(next) => setRoutines((prev) => prev?.map((x) => (x.id === r.id ? next : x)) ?? null)}
          onDeleted={() => setRoutines((prev) => prev?.filter((x) => x.id !== r.id) ?? null)}
          justMade={r.id === made}
        />
      ))}
      {adding || routines.length === 0 ? (
        <NewRoutine
          canCancel={routines.length > 0}
          onCancel={() => setAdding(false)}
          onMade={(r) => {
            // In the server's order: by start time.
            setRoutines((prev) => [...(prev ?? []), r].sort((a, b) => a.starts_at.localeCompare(b.starts_at) || a.id - b.id));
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
      <Appearance />
      <DaySettings />
      <ClaudeSettings demo={demo} />
      {!demo && <AccountSettings me={me} onDeleted={onDeleted} />}
    </section>
  );
}

function RoutineEditor({
  routine,
  run,
  onChange,
  onDeleted,
  justMade = false,
}: {
  routine: Routine;
  run: (change: () => Promise<unknown>, reload?: boolean) => Promise<void>;
  onChange: (r: Routine) => void;
  onDeleted: () => void;
  justMade?: boolean;
}) {
  const [name, setName] = useState(routine.name);
  const [newItem, setNewItem] = useState('');
  const card = useRef<HTMLElement>(null);
  useEffect(() => {
    if (justMade) card.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }, [justMade]);

  function save(next: Routine) {
    onChange(next);
    run(() => api.updateRoutine(next.id, { name: next.name, starts_at: next.starts_at, nudge_at: next.nudge_at }));
  }

  async function add(e: FormEvent) {
    e.preventDefault();
    const n = newItem.trim();
    if (!n) return;
    setNewItem('');
    await run(async () => {
      const it = await api.addItem(routine.id, n);
      onChange({ ...routine, items: [...routine.items, it] });
    });
  }

  function move(from: number, to: number) {
    if (to < 0 || to >= routine.items.length || to === from) return;
    const items = [...routine.items];
    const [it] = items.splice(from, 1);
    items.splice(to, 0, it);
    onChange({ ...routine, items });
    run(() => api.reorderItems(routine.id, items.map((i) => i.id)));
  }
  const reorder = useReorder<HTMLOListElement>(move);

  // Moved with the keyboard: its handle keeps the focus (the row's element moved).
  const keepFocus = useRef<number | null>(null);
  useEffect(() => {
    if (keepFocus.current === null) return;
    reorder.list.current?.querySelector<HTMLElement>(`[data-item="${keepFocus.current}"] .grip`)?.focus();
    keepFocus.current = null;
  }, [routine.items]);

  function remove() {
    if (!confirm(t('Delete {routine}, with its history?', { routine: routine.name }))) return;
    onDeleted();
    run(() => api.deleteRoutine(routine.id));
  }

  return (
    <article className={`card stack editor${justMade ? ' just-made' : ''}`} aria-label={routine.name} ref={card}>
      <input
        className="title-input"
        aria-label={t('Routine name')}
        value={name}
        onChange={(e) => setName(e.target.value)}
        onBlur={() => name.trim() && name.trim() !== routine.name && save({ ...routine, name: name.trim() })}
      />
      <div className="times">
        <label className="field">
          <span>{t('Shows from')}</span>
          <input
            type="time"
            value={routine.starts_at}
            required
            onChange={(e) => e.target.value && save({ ...routine, starts_at: e.target.value })}
          />
        </label>
        <label className="field">
          <span>{t('Reminder')}</span>
          <span className="row">
            <input
              type="checkbox"
              className="switch"
              aria-label={t('Remind me')}
              checked={routine.nudge_at !== null}
              onChange={(e) => save({ ...routine, nudge_at: e.target.checked ? addHour(routine.starts_at) : null })}
            />
            {routine.nudge_at !== null && (
              <input
                type="time"
                aria-label={t('Reminder time')}
                value={routine.nudge_at}
                onChange={(e) => e.target.value && save({ ...routine, nudge_at: e.target.value })}
              />
            )}
          </span>
        </label>
      </div>
      <p className="hint muted">
        {routine.nudge_at
          ? t('Your phone reminds you once at {time}, only if it isn’t done.', { time: routine.nudge_at })
          : t('No reminder.')}
      </p>
      <ol className={`edit-items${reorder.dragging !== null ? ' reordering' : ''}`} ref={reorder.list}>
        {routine.items.map((it, i) => (
          <ItemRow
            key={it.id}
            id={it.id}
            name={it.name}
            handle={reorder.handle(i)}
            style={reorder.rowStyle(i)}
            dragging={reorder.dragging === i}
            onRename={(n) => {
              onChange({ ...routine, items: routine.items.map((x) => (x.id === it.id ? { ...x, name: n } : x)) });
              run(() => api.renameItem(it.id, n));
            }}
            onStep={(by) => {
              keepFocus.current = it.id;
              move(i, i + by);
            }}
            onRemove={() => {
              onChange({ ...routine, items: routine.items.filter((x) => x.id !== it.id) });
              run(() => api.removeItem(it.id));
            }}
          />
        ))}
      </ol>
      <form className="row" onSubmit={add}>
        <input aria-label={t('New item')} placeholder={t('Add an item')} value={newItem} onChange={(e) => setNewItem(e.target.value)} />
        <button type="submit" disabled={!newItem.trim()}>
          {t('Add')}
        </button>
      </form>
      <button type="button" className="link danger" onClick={remove}>
        {t('Delete routine')}
      </button>
    </article>
  );
}

/** HH:MM an hour later, round the clock: where a reminder starts. */
function addHour(time: string): string {
  const [h, m] = time.split(':');
  return `${String((Number(h) + 1) % 24).padStart(2, '0')}:${m}`;
}

/** The next whole hour: when a new routine shows from, until it's changed. */
function nextHour(): string {
  return `${String((new Date().getHours() + 1) % 24).padStart(2, '0')}:00`;
}

/**
 * Making a routine: its name, when it shows, a reminder, and its first
 * items, all at once. Nothing is saved until "Create routine".
 */
function NewRoutine({ canCancel, onCancel, onMade }: { canCancel: boolean; onCancel: () => void; onMade: (r: Routine) => void }) {
  const [name, setName] = useState('');
  const [startsAt, setStartsAt] = useState(nextHour);
  const [nudgeAt, setNudgeAt] = useState<string | null>(null);
  const [items, setItems] = useState<string[]>([]);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const nameInput = useRef<HTMLInputElement>(null);
  const card = useRef<HTMLElement>(null);

  useEffect(() => {
    nameInput.current?.focus({ preventScroll: true });
    card.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }, []);

  function addDraft() {
    const n = draft.trim();
    if (n) setItems((prev) => [...prev, n]);
    setDraft('');
  }

  // Enter in the item field adds the item; it doesn't make the routine.
  function onItemKey(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === 'Enter' && !e.nativeEvent.isComposing) {
      e.preventDefault();
      addDraft();
    }
  }

  // A pasted list (one item per line) becomes that many items.
  function onItemPaste(e: ClipboardEvent<HTMLInputElement>) {
    const lines = e.clipboardData
      .getData('text')
      .split(/\r?\n/)
      .map((l) => l.replace(/^\s*(?:[-*•]|\d+[.)])\s*/, '').trim())
      .filter(Boolean);
    if (lines.length < 2) return;
    e.preventDefault();
    setItems((prev) => [...prev, ...lines]);
  }

  async function create(e: FormEvent) {
    e.preventDefault();
    const n = name.trim();
    if (!n || busy) return;
    // Typed but not added yet: it's still meant to be in it.
    const all = draft.trim() ? [...items, draft.trim()] : items;
    setBusy(true);
    setError('');
    try {
      onMade(await api.createRoutine({ name: n, starts_at: startsAt, nudge_at: nudgeAt, items: all }));
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <article className="card stack new-routine" aria-label={t('New routine')} ref={card}>
      <form className="stack" onSubmit={create} onKeyDown={(e) => e.key === 'Escape' && canCancel && onCancel()}>
        <h2>{t('New routine')}</h2>
        <label className="field">
          <span>{t('Name')}</span>
          <input
            ref={nameInput}
            value={name}
            maxLength={60}
            placeholder={t('Morning, Gym, Before bed…')}
            enterKeyHint="next"
            onChange={(e) => setName(e.target.value)}
          />
        </label>
        <div className="times">
          <label className="field">
            <span>{t('Shows from')}</span>
            <input type="time" value={startsAt} required onChange={(e) => e.target.value && setStartsAt(e.target.value)} />
          </label>
          <div className="field">
            <span>{t('Reminder')}</span>
            <span className="row">
              <input
                type="checkbox"
                className="switch"
                aria-label={t('Remind me')}
                checked={nudgeAt !== null}
                onChange={(e) => setNudgeAt(e.target.checked ? addHour(startsAt) : null)}
              />
              {nudgeAt !== null && (
                <input type="time" aria-label={t('Reminder time')} value={nudgeAt} onChange={(e) => e.target.value && setNudgeAt(e.target.value)} />
              )}
            </span>
          </div>
        </div>
        <p className="hint muted">
          {nudgeAt
            ? t('Your phone reminds you once at {time}, only if it isn’t done.', { time: nudgeAt })
            : t('It shows on Today from {time}.', { time: startsAt })}
        </p>
        <div className="field">
          <span>{t('Items')}</span>
          {items.length > 0 && (
            <ol className="draft-items">
              {items.map((it, i) => (
                <li key={`${i}-${it}`} className="row">
                  <span className="draft-n" aria-hidden="true">
                    {i + 1}
                  </span>
                  <span className="grow">{it}</span>
                  <button
                    type="button"
                    className="icon-button"
                    aria-label={t('Remove {item}', { item: it })}
                    onClick={() => setItems((prev) => prev.filter((_, j) => j !== i))}
                  >
                    <Icon name="remove" />
                  </button>
                </li>
              ))}
            </ol>
          )}
          <span className="row">
            <input
              aria-label={t('New item')}
              placeholder={items.length ? t('Add another') : t('e.g. Drink water')}
              value={draft}
              maxLength={60}
              enterKeyHint="enter"
              onChange={(e) => setDraft(e.target.value)}
              onKeyDown={onItemKey}
              onPaste={onItemPaste}
            />
            <button type="button" className="secondary" disabled={!draft.trim()} onClick={addDraft}>
              {t('Add')}
            </button>
          </span>
          <span className="hint-text muted">{t('Press Enter to add each one, or paste a list.')}</span>
        </div>
        {error && (
          <p role="alert" className="error">
            {error}
          </p>
        )}
        <div className="row">
          <button type="submit" disabled={!name.trim() || busy}>
            {t('Create routine')}
          </button>
          {canCancel && (
            <button type="button" className="secondary" onClick={onCancel}>
              {t('Cancel')}
            </button>
          )}
        </div>
      </form>
    </article>
  );
}

/** Light, dark, or the device's: kept in this browser. */
function Appearance() {
  const [picked, setPicked] = useState<Theme>(theme);
  const choices: { value: Theme; label: string }[] = [
    { value: 'auto', label: t('Auto') },
    { value: 'light', label: t('Light') },
    { value: 'dark', label: t('Dark') },
  ];
  return (
    <article className="card stack" aria-label={t('Appearance')}>
      <h2>{t('Appearance')}</h2>
      <div className="segmented" role="radiogroup" aria-label={t('Theme')}>
        {choices.map((c) => (
          <label key={c.value} className={picked === c.value ? 'on' : undefined}>
            <input
              type="radio"
              name="theme"
              value={c.value}
              checked={picked === c.value}
              onChange={() => {
                setTheme(c.value);
                setPicked(c.value);
              }}
            />
            {c.label}
          </label>
        ))}
      </div>
      <p className="hint muted">{t('Auto follows your device. Kept in this browser.')}</p>
    </article>
  );
}

/**
 * An item in the editor: a handle to drag it (or move it with the arrow
 * keys), its name to edit in place, and a cross to take it out.
 */
function ItemRow({
  id,
  name,
  handle,
  style,
  dragging,
  onRename,
  onStep,
  onRemove,
}: {
  id: number;
  name: string;
  handle: ReturnType<ReturnType<typeof useReorder>['handle']>;
  style: CSSProperties | undefined;
  dragging: boolean;
  onRename: (name: string) => void;
  onStep: (by: -1 | 1) => void;
  onRemove: () => void;
}) {
  const [value, setValue] = useState(name);
  useEffect(() => setValue(name), [name]);
  return (
    <li className={`row${dragging ? ' dragging' : ''}`} style={style} data-item={id}>
      <button
        type="button"
        className="icon-button grip"
        aria-label={t('Reorder {item}', { item: name })}
        title={t('Drag to reorder, or use the arrow keys')}
        {...handle}
        onKeyDown={(e) => {
          if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
            e.preventDefault();
            onStep(e.key === 'ArrowUp' ? -1 : 1);
          }
        }}
      >
        <Icon name="grip" />
      </button>
      <input
        className="grow plain"
        aria-label={t('Item name')}
        value={value}
        onChange={(e) => setValue(e.target.value)}
        onBlur={() => (value.trim() && value.trim() !== name ? onRename(value.trim()) : setValue(name))}
      />
      <button type="button" className="icon-button" aria-label={t('Remove {item}', { item: name })} onClick={onRemove}>
        <Icon name="remove" />
      </button>
    </li>
  );
}

/**
 * The account, and deleting it with everything in it (confirmed with the
 * password, or the email for an account that signs in with Google). The
 * privacy policy (and the Play Store listing) point here.
 */
function AccountSettings({ me, onDeleted }: { me: Me; onDeleted: () => void }) {
  const [open, setOpen] = useState(false);
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function remove(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      await api.deleteAccount(me.has_password ? { password: confirm } : { email: confirm });
      onDeleted();
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <article className="card stack" aria-label={t('Account')} id="account">
      <h2>{t('Account')}</h2>
      <p className="hint-text">{me.email}</p>
      {!open ? (
        <button type="button" className="link danger" onClick={() => setOpen(true)}>
          {t('Delete account')}
        </button>
      ) : (
        <form className="stack" onSubmit={remove}>
          <p className="hint-text">{t('This deletes your account and everything in it: routines, history and connections. It can’t be undone.')}</p>
          <label className="field">
            <span>{me.has_password ? t('Password') : t('Type your email to confirm')}</span>
            <input
              type={me.has_password ? 'password' : 'email'}
              autoComplete={me.has_password ? 'current-password' : 'off'}
              value={confirm}
              onChange={(e) => setConfirm(e.target.value)}
            />
          </label>
          {error && (
            <p role="alert" className="error">
              {error}
            </p>
          )}
          <div className="row">
            <button type="submit" className="danger-fill" disabled={busy || !confirm}>
              {t('Delete account')}
            </button>
            <button type="button" className="secondary" onClick={() => setOpen(false)}>
              {t('Cancel')}
            </button>
          </div>
        </form>
      )}
    </article>
  );
}

/** When a day starts, and in which time zone. */
function DaySettings() {
  const [settings, setSettings] = useState<Settings | null>(cached.settings);
  const [error, setError] = useState('');
  useEffect(() => {
    api.settings().then(setSettings, (err) => setError(errorMessage(err)));
  }, []);
  if (!settings) return error ? <p className="error">{error}</p> : null;

  async function save(next: Settings) {
    setSettings(next);
    setError('');
    try {
      setSettings(await api.updateSettings(next));
    } catch (err) {
      setError(errorMessage(err));
    }
  }
  const device = Intl.DateTimeFormat().resolvedOptions().timeZone;
  return (
    <article className="card stack" aria-label={t('Days')}>
      <h2>{t('Days')}</h2>
      <label className="field">
        <span>{t('A new day starts at')}</span>
        <input
          type="time"
          max="12:00"
          value={settings.day_starts_at}
          onChange={(e) => e.target.value && save({ ...settings, day_starts_at: e.target.value })}
        />
      </label>
      <p className="hint muted">{t('Until then, ticks still count for the day before.')}</p>
      <p className="row">
        <span className="grow">
          {t('Time zone')}: <strong>{settings.time_zone}</strong>
        </span>
        {settings.time_zone !== device && (
          <button type="button" className="link" onClick={() => save({ ...settings, time_zone: device })}>
            {t('Use {zone}', { zone: device })}
          </button>
        )}
      </p>
      {error && <p className="error">{error}</p>}
    </article>
  );
}
