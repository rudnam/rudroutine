// Today: the routine whose time it is, ticked one tap per item. The other
// routines wait below, folded. See internal/routine for the API side.
import { useCallback, useEffect, useState } from 'react';
import { api, errorMessage, type DayRoutine, type Today } from '../../api';
import { t } from '../../i18n';
import { formatDay, shiftDay } from '../../days';

export function TodayPage() {
  const [today, setToday] = useState<Today | null>(null);
  // A day other than today, to tick what was forgotten (up to 30 days back).
  const [day, setDay] = useState<string | null>(null);
  const [actualToday, setActualToday] = useState<string | null>(null);
  const [open, setOpen] = useState<number | null>(null);
  const [error, setError] = useState('');

  const load = useCallback(
    async (d: string | null) => {
      try {
        const data = await api.today(d ?? undefined);
        setToday(data);
        if (!d) setActualToday(data.day);
        setError('');
      } catch (err) {
        setError(errorMessage(err));
      }
    },
    [],
  );

  useEffect(() => {
    load(day);
  }, [day, load]);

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

  /** Changes one routine in place; reloads if the server says no. */
  function update(id: number, change: (r: DayRoutine) => DayRoutine) {
    setToday((prev) => prev && { ...prev, routines: prev.routines.map((r) => (r.id === id ? change(r) : r)) });
  }

  async function toggle(r: DayRoutine, itemId: number, done: boolean) {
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

  return (
    <section className="stack today">
      <div className="day-bar">
        <button
          type="button"
          className="icon-button"
          aria-label={t('Previous day')}
          disabled={today.day <= earliest}
          onClick={() => setDay(shiftDay(today.day, -1))}
        >
          ‹
        </button>
        <span className="grow day-label">
          {isToday ? t('Today') : formatDay(today.day)}
          {isToday && <span className="muted"> · {formatDay(today.day)}</span>}
        </span>
        {!isToday && (
          <button type="button" className="link" onClick={() => setDay(null)}>
            {t('Back to today')}
          </button>
        )}
      </div>
      {error && (
        <p role="alert" className="error">
          {error}
        </p>
      )}
      {today.routines.length === 0 && (
        <div className="card empty">
          <p>{t('No routines yet.')}</p>
          <a className="button" href="#/routines">
            {t('Make a routine')}
          </a>
        </div>
      )}
      {current && (
        <RoutineCard routine={current} main onToggle={toggle} onOff={setOff} isToday={isToday} />
      )}
      {others.map((r) =>
        open === r.id || !isToday ? (
          <RoutineCard
            key={r.id}
            routine={r}
            onToggle={toggle}
            onOff={setOff}
            isToday={isToday}
            onFold={isToday ? () => setOpen(null) : undefined}
          />
        ) : (
          <button key={r.id} type="button" className="card folded" onClick={() => setOpen(r.id)}>
            <span className="grow routine-name">{r.name}</span>
            <Progress routine={r} />
          </button>
        ),
      )}
    </section>
  );
}

function Progress({ routine }: { routine: DayRoutine }) {
  if (routine.off) return <span className="muted">{t('Not today')}</span>;
  const done = routine.items.filter((i) => i.done).length;
  const all = done === routine.items.length && done > 0;
  return (
    <span className={all ? 'count all' : 'count'} aria-label={t('{done} of {total} done', { done, total: routine.items.length })}>
      {done} / {routine.items.length}
    </span>
  );
}

function RoutineCard({
  routine,
  main,
  isToday,
  onToggle,
  onOff,
  onFold,
}: {
  routine: DayRoutine;
  main?: boolean;
  isToday: boolean;
  onToggle: (r: DayRoutine, itemId: number, done: boolean) => void;
  onOff: (r: DayRoutine, off: boolean) => void;
  onFold?: () => void;
}) {
  const done = routine.items.filter((i) => i.done).length;
  const finished = done === routine.items.length && done > 0;
  return (
    <article className={main ? 'card routine main' : 'card routine'} aria-label={routine.name}>
      <header className="row routine-head">
        {main ? <h1 className="grow">{routine.name}</h1> : <h2 className="grow">{routine.name}</h2>}
        <Progress routine={routine} />
        {onFold && (
          <button type="button" className="icon-button" aria-label={t('Fold')} onClick={onFold}>
            ⌃
          </button>
        )}
      </header>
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
                <label className={it.done ? 'item done' : 'item'}>
                  <input type="checkbox" checked={it.done} onChange={(e) => onToggle(routine, it.id, e.target.checked)} />
                  <span className="tick" aria-hidden="true" />
                  <span className="grow">{it.name}</span>
                </label>
              </li>
            ))}
          </ul>
          {finished ? (
            <p className="finished" role="status">
              {t('{routine} done.', { routine: routine.name })}
            </p>
          ) : (
            <button type="button" className="link quiet" onClick={() => onOff(routine, true)}>
              {isToday ? t('Not today') : t('Not this day')}
            </button>
          )}
        </>
      )}
    </article>
  );
}
