// Today: the routine whose time it is, ticked one tap per item, in a panel
// the colour of the sky at its start time. The other routines wait below,
// folded into one list. See internal/routine for the API side.
import { useCallback, useEffect, useState } from 'react';
import { api, cached, errorMessage, type DayRoutine, type Today } from '../../api';
import { Icon } from '../../components/Icon';
import { t } from '../../i18n';
import { formatDay, shiftDay } from '../../days';

/**
 * Once Today is drawn, asks for the other tabs' data while nothing else is
 * going on, so opening them is instant.
 */
function prefetchOtherTabs(demo?: boolean) {
  const idle = window.requestIdleCallback ?? ((f: () => void) => setTimeout(f, 200));
  idle(() => {
    const ignore = () => {};
    api.history().catch(ignore);
    api.routines().catch(ignore);
    api.settings().catch(ignore);
    if (!demo) api.mcpTokens().catch(ignore);
  });
}

export function TodayPage({ demo }: { demo?: boolean }) {
  const [today, setToday] = useState<Today | null>(cached.today);
  // A day other than today, to tick what was forgotten (up to 30 days back).
  const [day, setDay] = useState<string | null>(null);
  const [actualToday, setActualToday] = useState<string | null>(() => cached.today()?.day ?? null);
  const [open, setOpen] = useState<number | null>(null);
  const [error, setError] = useState('');
  // Motion answers what was just done, never what was already so when the
  // page loaded: the item last ticked (its pop, the count's roll, the sunrise
  // when it finishes a routine), and which way the day last moved.
  const [justTicked, setJustTicked] = useState<number | null>(null);
  const [moved, setMoved] = useState<'back' | 'forward' | null>(null);

  const load = useCallback(
    async (d: string | null) => {
      try {
        const data = await api.today(d ?? undefined);
        setToday(data);
        if (!d) setActualToday(data.day);
        setError('');
        // The day before, ready for the back arrow.
        api.today(shiftDay(data.day, -1)).catch(() => {});
      } catch (err) {
        setError(errorMessage(err));
      }
    },
    [],
  );

  useEffect(() => {
    load(day);
  }, [day, load]);

  useEffect(() => prefetchOtherTabs(demo), [demo]);

  // Coming back to the app (or the tab): the day or the routine may have
  // moved on, and the widget may have ticked things.
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === 'visible') load(day);
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [day, load]);

  if (!today) {
    return error ? <p role="alert" className="error">{error}</p> : <p className="muted">{t('Loading…')}</p>;
  }

  const isToday = day === null || day === actualToday;
  // On a past day, every routine shows open: it's for ticking what was forgotten.
  const currentId = isToday ? today.current_routine_id : today.routines[0]?.id;
  const current = today.routines.find((r) => r.id === currentId);
  const others = today.routines.filter((r) => r.id !== currentId);
  const opened = others.filter((r) => open === r.id || !isToday);
  const folded = others.filter((r) => !opened.includes(r));

  /** Changes one routine in place; reloads if the server says no. */
  function update(id: number, change: (r: DayRoutine) => DayRoutine) {
    setToday((prev) => prev && { ...prev, routines: prev.routines.map((r) => (r.id === id ? change(r) : r)) });
  }

  async function toggle(r: DayRoutine, itemId: number, done: boolean) {
    setJustTicked(done ? itemId : null);
    update(r.id, (x) => ({ ...x, items: x.items.map((it) => (it.id === itemId ? { ...it, done } : it)) }));
    try {
      await api.check(itemId, today!.day, done);
    } catch (err) {
      setError(errorMessage(err));
      load(day);
    }
  }

  async function setOff(r: DayRoutine, off: boolean) {
    update(r.id, (x) => ({ ...x, off }));
    try {
      await api.setOff(r.id, today!.day, off);
    } catch (err) {
      setError(errorMessage(err));
      load(day);
    }
  }

  const earliest = actualToday ? shiftDay(actualToday, -30) : today.day;
  /** The day after the one shown; back to "today" (null) when it gets there. */
  function next() {
    const d = shiftDay(today!.day, 1);
    go('forward', actualToday && d >= actualToday ? null : d);
  }
  function go(direction: 'back' | 'forward', d: string | null) {
    setMoved(direction);
    setJustTicked(null);
    setDay(d);
    // A day seen or fetched before shows at once; load() then refreshes it.
    const known = cached.today(d ?? undefined);
    if (known) setToday(known);
  }

  return (
    <section className="stack today">
      <div className="day-bar">
        <button
          type="button"
          className="icon-button"
          aria-label={t('Previous day')}
          disabled={today.day <= earliest}
          onClick={() => go('back', shiftDay(today.day, -1))}
        >
          <Icon name="back" />
        </button>
        <span className="grow day-label">
          {isToday ? (
            <>
              <strong>{t('Today')}</strong> · {formatDay(today.day)}
            </>
          ) : (
            <strong>{formatDay(today.day)}</strong>
          )}
        </span>
        {!isToday && (
          <button type="button" className="link" onClick={() => go('forward', null)}>
            {t('Back to today')}
          </button>
        )}
        <button type="button" className="icon-button" aria-label={t('Next day')} disabled={isToday} onClick={next}>
          <Icon name="forward" />
        </button>
      </div>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {/* A new key per day: the day's routines slide in the way it moved. */}
      <div key={today.day} className={moved ? `stack day-content from-${moved}` : 'stack day-content'}>
      {today.routines.length === 0 && (
        <div className="card empty">
          <p>{t('No routines yet.')}</p>
          <a className="button" href="#/routines?new">
            {t('Make a routine')}
          </a>
        </div>
      )}
      {current && <RoutineCard routine={current} main justTicked={justTicked} onToggle={toggle} onOff={setOff} isToday={isToday} />}
      {opened.map((r) => (
        <RoutineCard
          key={r.id}
          routine={r}
          justTicked={justTicked}
          unfolding={isToday}
          onToggle={toggle}
          onOff={setOff}
          isToday={isToday}
          onFold={isToday ? () => setOpen(null) : undefined}
        />
      ))}
      {folded.length > 0 && (
        <div className="others">
          {folded.map((r) => (
            <button key={r.id} type="button" className="folded" onClick={() => setOpen(r.id)}>
              <span className="swatch" data-sky={sky(r.starts_at)} aria-hidden="true" />
              <span className="grow routine-name">{r.name}</span>
              <span className="muted small">{r.starts_at}</span>
              <Progress routine={r} />
            </button>
          ))}
        </div>
      )}
      </div>
    </section>
  );
}

/** The sky at a routine's start time, for its colours: see .sky in styles.css. */
export function sky(startsAt: string): 'dawn' | 'day' | 'dusk' | 'night' {
  const hour = Number(startsAt.slice(0, 2));
  if (hour >= 4 && hour < 10) return 'dawn';
  if (hour >= 10 && hour < 16) return 'day';
  if (hour >= 16 && hour < 20) return 'dusk';
  return 'night';
}

/** "3 / 5"; with roll, the number rolls up into place (a new key restarts it). */
function Progress({ routine, roll }: { routine: DayRoutine; roll?: boolean }) {
  if (routine.off) return <span className="count muted">{t('Not today')}</span>;
  const done = routine.items.filter((i) => i.done).length;
  const all = done === routine.items.length && done > 0;
  return (
    <span className={all ? 'count all' : 'count'} aria-label={t('{done} of {total} done', { done, total: routine.items.length })}>
      <span key={done} className={roll ? 'n roll' : 'n'}>
        {done}
      </span>{' '}
      / {routine.items.length}
    </span>
  );
}

/** One segment per item, filled as they're ticked. */
function Meter({ routine }: { routine: DayRoutine }) {
  return (
    <span className="meter" aria-hidden="true">
      {routine.items.map((it) => (
        <i key={it.id} className={it.done ? 'on' : undefined} />
      ))}
    </span>
  );
}

function RoutineCard({
  routine,
  main,
  isToday,
  justTicked,
  unfolding,
  onToggle,
  onOff,
  onFold,
}: {
  routine: DayRoutine;
  main?: boolean;
  isToday: boolean;
  /** The item just ticked, anywhere on the page. */
  justTicked: number | null;
  /** Opened from the list just now: it unfolds into place. */
  unfolding?: boolean;
  onToggle: (r: DayRoutine, itemId: number, done: boolean) => void;
  onOff: (r: DayRoutine, off: boolean) => void;
  onFold?: () => void;
}) {
  const done = routine.items.filter((i) => i.done).length;
  const finished = done === routine.items.length && done > 0;
  // Ticked here just now, rather than already so when the page loaded.
  const live = routine.items.some((i) => i.id === justTicked);
  const classes = ['sky', 'routine', main && 'main', unfolding && 'unfolding', finished && 'all-done', finished && live && 'celebrate'];
  return (
    <article className={classes.filter(Boolean).join(' ')} data-sky={sky(routine.starts_at)} aria-label={routine.name}>
      <header className="sky-head">
        <p className="when">{t('From {time}', { time: routine.starts_at })}</p>
        <div className="row routine-head">
          {main ? <h1 className="grow">{routine.name}</h1> : <h2 className="grow">{routine.name}</h2>}
          {onFold && (
            <button type="button" className="icon-button" aria-label={t('Fold')} onClick={onFold}>
              <Icon name="fold" />
            </button>
          )}
        </div>
        <div className="progress">
          {!routine.off && <Meter routine={routine} />}
          <Progress routine={routine} roll={live} />
        </div>
      </header>
      <div className="sheet">
        {routine.off ? (
          <p className="muted off-line">
            {isToday ? t('Set aside for today.') : t('Set aside for this day.')}{' '}
            <button type="button" className="link" onClick={() => onOff(routine, false)}>
              {t('Undo')}
            </button>
          </p>
        ) : (
          <>
            <ul className="items">
              {routine.items.map((it) => (
                <li key={it.id}>
                  <label className={it.done ? (it.id === justTicked ? 'item done just' : 'item done') : 'item'}>
                    <input type="checkbox" checked={it.done} onChange={(e) => onToggle(routine, it.id, e.target.checked)} />
                    <span className="tick" aria-hidden="true">
                      <svg viewBox="0 0 24 24">
                        <path d="M5 12.5l4.5 4.5L19 7.5" />
                      </svg>
                    </span>
                    <span className="grow">{it.name}</span>
                  </label>
                </li>
              ))}
            </ul>
            {/* For screen readers; on screen, the ticks, count and sun say it's done. */}
            <p className="sr-only" role="status">
              {finished ? t('{routine} done.', { routine: routine.name }) : ''}
            </p>
            {!finished && (
              <button type="button" className="link quiet" onClick={() => onOff(routine, true)}>
                {isToday ? t('Not today') : t('Not this day')}
              </button>
            )}
          </>
        )}
      </div>
    </article>
  );
}
