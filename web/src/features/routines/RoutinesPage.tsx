// Routines: what's in each one, when it starts, and when the phone reminds
// you. Changes save as you make them; there's no Save button.
import { useEffect, useState, type FormEvent } from 'react';
import { api, cached, errorMessage, type Me, type Routine, type Settings } from '../../api';
import { Icon } from '../../components/Icon';
import { t } from '../../i18n';
import { ClaudeSettings } from '../claude/ClaudeSettings';

export function RoutinesPage({ me, onDeleted }: { me: Me; onDeleted: () => void }) {
  const demo = me.demo;
  const [routines, setRoutines] = useState<Routine[] | null>(cached.routines);
  const [error, setError] = useState('');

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

  async function addRoutine() {
    await run(() => api.createRoutine({ name: t('New routine'), starts_at: '12:00', nudge_at: null }), true);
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
        />
      ))}
      <button type="button" className="secondary" onClick={addRoutine}>
        {t('Add a routine')}
      </button>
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
}: {
  routine: Routine;
  run: (change: () => Promise<unknown>, reload?: boolean) => Promise<void>;
  onChange: (r: Routine) => void;
  onDeleted: () => void;
}) {
  const [name, setName] = useState(routine.name);
  const [newItem, setNewItem] = useState('');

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

  function move(index: number, by: number) {
    const items = [...routine.items];
    const [it] = items.splice(index, 1);
    items.splice(index + by, 0, it);
    onChange({ ...routine, items });
    run(() => api.reorderItems(routine.id, items.map((i) => i.id)));
  }

  function remove() {
    if (!confirm(t('Delete {routine}, with its history?', { routine: routine.name }))) return;
    onDeleted();
    run(() => api.deleteRoutine(routine.id));
  }

  return (
    <article className="card stack editor" aria-label={routine.name}>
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
              onChange={(e) => save({ ...routine, nudge_at: e.target.checked ? '09:00' : null })}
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
      <ol className="edit-items">
        {routine.items.map((it, i) => (
          <ItemRow
            key={it.id}
            name={it.name}
            first={i === 0}
            last={i === routine.items.length - 1}
            onRename={(n) => {
              onChange({ ...routine, items: routine.items.map((x) => (x.id === it.id ? { ...x, name: n } : x)) });
              run(() => api.renameItem(it.id, n));
            }}
            onUp={() => move(i, -1)}
            onDown={() => move(i, 1)}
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

function ItemRow({
  name,
  first,
  last,
  onRename,
  onUp,
  onDown,
  onRemove,
}: {
  name: string;
  first: boolean;
  last: boolean;
  onRename: (name: string) => void;
  onUp: () => void;
  onDown: () => void;
  onRemove: () => void;
}) {
  const [value, setValue] = useState(name);
  useEffect(() => setValue(name), [name]);
  return (
    <li className="row">
      <input
        className="grow plain"
        aria-label={t('Item name')}
        value={value}
        onChange={(e) => setValue(e.target.value)}
        onBlur={() => (value.trim() && value.trim() !== name ? onRename(value.trim()) : setValue(name))}
      />
      <button type="button" className="icon-button" aria-label={t('Move {item} up', { item: name })} disabled={first} onClick={onUp}>
        <Icon name="up" />
      </button>
      <button type="button" className="icon-button" aria-label={t('Move {item} down', { item: name })} disabled={last} onClick={onDown}>
        <Icon name="down" />
      </button>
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
