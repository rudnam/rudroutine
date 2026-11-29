// Making a routine: its name, when it shows, which days, a reminder, and
// its first items, all at once. Nothing is saved until "Create routine".
import { useEffect, useRef, useState, type ClipboardEvent, type FormEvent, type KeyboardEvent } from 'react';
import { api, errorMessage, type Routine } from '../../api';
import { Icon } from '../../components/Icon';
import { t } from '../../i18n';
import { useReorder } from './reorder';
import { everyDay, WeekdayPicker } from './weekdays';

/** HH:MM an hour later, round the clock: where a reminder starts. */
export function addHour(time: string): string {
  const [h, m] = time.split(':');
  return `${String((Number(h) + 1) % 24).padStart(2, '0')}:${m}`;
}

/** The next whole hour: when a new routine shows from, until it's changed. */
function nextHour(): string {
  return `${String((new Date().getHours() + 1) % 24).padStart(2, '0')}:00`;
}

/** The reminder, said plainly: on the web it comes from the Android app. */
export function reminderText(nudgeAt: string | null, startsAt: string): string {
  return nudgeAt
    ? t('The Android app reminds you once at {time}, only if it isn’t done.', { time: nudgeAt })
    : t('It shows on Today from {time}.', { time: startsAt });
}

/** A pasted list, one item per line, without its bullets or numbers. */
export function pastedLines(text: string): string[] {
  return text
    .split(/\r?\n/)
    .map((l) => l.replace(/^\s*(?:[-*•]|\d+[.)])\s*/, '').trim().slice(0, 60))
    .filter(Boolean);
}

export function NewRoutine({ canCancel, onCancel, onMade }: { canCancel: boolean; onCancel: () => void; onMade: (r: Routine) => void }) {
  const [name, setName] = useState('');
  const [startsAt, setStartsAt] = useState(nextHour);
  const [nudgeAt, setNudgeAt] = useState<string | null>(null);
  const [weekdays, setWeekdays] = useState(everyDay);
  const [items, setItems] = useState<string[]>([]);
  const [draft, setDraft] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const nameInput = useRef<HTMLInputElement>(null);
  const card = useRef<HTMLElement>(null);
  const reorder = useReorder<HTMLOListElement>((from, to) =>
    setItems((prev) => {
      const next = [...prev];
      next.splice(to, 0, ...next.splice(from, 1));
      return next;
    }),
  );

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

  function onItemPaste(e: ClipboardEvent<HTMLInputElement>) {
    const lines = pastedLines(e.clipboardData.getData('text'));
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
      onMade(await api.createRoutine({ name: n, starts_at: startsAt, nudge_at: nudgeAt, weekdays, items: all }));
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
        <p className="hint muted">{reminderText(nudgeAt, startsAt)}</p>
        <div className="field">
          <span>{t('Days of the week')}</span>
          <WeekdayPicker value={weekdays} onChange={setWeekdays} />
        </div>
        <div className="field">
          <span>{t('Items')}</span>
          {items.length > 0 && (
            <ol className={`draft-items${reorder.dragging !== null ? ' reordering' : ''}`} ref={reorder.list}>
              {items.map((it, i) => (
                <li key={`${i}-${it}`} className={`row${reorder.dragging === i ? ' dragging' : ''}`} style={reorder.rowStyle(i)}>
                  <button type="button" className="icon-button grip" aria-label={t('Reorder {item}', { item: it })} {...reorder.handle(i)}>
                    <Icon name="grip" />
                  </button>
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
