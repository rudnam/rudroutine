// A habit's whole history, opened from History: a month at a time, the
// latest first, each a Sunday-to-Saturday calendar with the same two marks
// (done, not done). A month starts at the week the habit began, and the
// current one ends today, so there are no rows of nothing. A move between
// routines is said once, in the month it happened.
import { useEffect, useRef, useState } from 'react';
import { api, cached, errorMessage, type HabitDay, type HabitHistory } from '../../api';
import { Icon } from '../../components/Icon';
import { t } from '../../i18n';
import { locale } from '../../language';
import { formatDay, shiftDay, weekday, weekdayNames } from '../../days';
import { href } from '../../router';

export function HabitPage({ id }: { id: number }) {
  const [habit, setHabit] = useState<HabitHistory | null>(() => cached.habit(id));
  const [error, setError] = useState('');
  // Fetched after the page slid in: the months rise in when they come.
  const late = useRef(!habit);

  useEffect(() => {
    api.habit(id).then(setHabit, (err) => setError(errorMessage(err)));
  }, [id]);

  const back = (
    <a className="back" href={href('history')}>
      <Icon name="back" />
      {t('History')}
    </a>
  );
  if (!habit) {
    return (
      <section className="stack">
        {back}
        {error ? (
          <p role="alert" className="error">
            {error}
          </p>
        ) : (
          <p className="muted loading">{t('Loading…')}</p>
        )}
      </section>
    );
  }

  return (
    <section className="stack habit-page">
      {back}
      <div>
        <h1>{habit.name}</h1>
        <p className="muted">{t('{routine} · since {day}', { routine: habit.routine, day: monthDay(habit.from) })}</p>
      </div>
      <div className={late.current ? 'months arrived' : 'months'}>
        {months(habit).map((m) => (
          <Month key={m.first} habit={habit} {...m} />
        ))}
      </div>
    </section>
  );
}

/** The months it has days in, the latest first: each from its first day shown to its last. */
function months(h: HabitHistory): { first: string; last: string }[] {
  const out: { first: string; last: string }[] = [];
  let last = h.to;
  while (last >= h.from) {
    const start = `${last.slice(0, 8)}01`;
    const first = start < h.from ? h.from : start;
    out.push({ first, last });
    last = shiftDay(start, -1);
  }
  return out;
}

function Month({ habit, first, last }: { habit: HabitHistory; first: string; last: string }) {
  const offset = (day: string) => Math.round((Date.parse(day) - Date.parse(habit.from)) / 86_400_000);
  const days: string[] = [];
  for (let d = first; d <= last; d = shiftDay(d, 1)) days.push(d);
  const states = days.map((d) => habit.days[offset(d)] ?? '');
  const done = states.filter((s) => s === 'done').length;
  const of = done + states.filter((s) => s === 'missed').length;
  const name = new Date(`${first}T00:00:00Z`).toLocaleDateString(locale(), {
    month: 'long',
    year: first.slice(0, 4) === habit.to.slice(0, 4) ? undefined : 'numeric',
    timeZone: 'UTC',
  });
  const moves = habit.moves.filter((m) => m.day >= first && m.day <= last);

  return (
    <article className="card stack month" aria-label={name}>
      <div className="habit-head">
        <h2 className="grow">{name}</h2>
        {of > 0 && <span className="habit-count">{t('{done} of {days}', { done, days: of })}</span>}
      </div>
      <div className="calendar" role="img" aria-label={t('{habit}: done {done} of {days} days', { habit: `${habit.name}, ${name}`, done, days: of })}>
        {weekdayNames().map((w, i) => (
          <span key={`w${i}`} className="weekday">
            {w}
          </span>
        ))}
        {Array.from({ length: weekday(first) }, (_, i) => (
          <span key={`b${i}`} />
        ))}
        {days.map((d, i) => (
          <span key={d} className="calendar-day" title={formatDay(d)}>
            <Dot state={states[i]} day={d} />
          </span>
        ))}
      </div>
      {moves.map((m) => (
        <p key={m.day} className="muted small">
          {t('Moved from {from} on {day}', { from: m.from, day: monthDay(m.day) })}
        </p>
      ))}
    </article>
  );
}

function Dot({ day, state }: { day: string; state: HabitDay }) {
  // As in History: today not done yet looks like a day not done.
  const kind = state === 'done' ? 'done' : state === 'missed' || state === 'today' ? 'missed' : '';
  return <span className={`habit-day ${kind}`} data-day={day} />;
}

/** e.g. "Sep 22" (or "9月22日"). */
function monthDay(day: string): string {
  return new Date(`${day}T00:00:00Z`).toLocaleDateString(locale(), { month: 'short', day: 'numeric', timeZone: 'UTC' });
}
