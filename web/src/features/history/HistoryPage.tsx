// History: each habit (an item, followed if it moved to another routine) as
// a line of its last five weeks, and the habits taken out, folded away at
// the end. Two marks only: done, and not done. A day nothing was expected
// (before the habit began, a day off, "not today") is empty, and past days
// show as they were, whatever changed since. No streaks, no scores for what
// was dropped: what's useful is what to change.
import { useEffect, useState } from 'react';
import { api, cached, errorMessage, type HabitDay, type Habits } from '../../api';
import { Icon } from '../../components/Icon';
import { t, tn } from '../../i18n';
import { formatDays, shiftDay, weekday } from '../../days';

const WEEKS = 5;

export function HistoryPage() {
  const [habits, setHabits] = useState<Habits | null>(() => cached.habits(WEEKS * 7));
  const [error, setError] = useState('');
  const [pastOpen, setPastOpen] = useState(false);

  useEffect(() => {
    api.habits(WEEKS * 7).then(setHabits, (err) => setError(errorMessage(err)));
  }, []);

  if (!habits) {
    return error ? <p role="alert" className="error">{error}</p> : <p className="muted">{t('Loading…')}</p>;
  }

  // Five weeks, Monday to Sunday, ending with this week; days after today are empty.
  const first = shiftDay(habits.to, -weekday(habits.to) - (WEEKS - 1) * 7);
  const weeks = Array.from({ length: WEEKS }, (_, w) => Array.from({ length: 7 }, (_, d) => shiftDay(first, w * 7 + d)));
  const offset = (day: string) => Math.round((Date.parse(day) - Date.parse(habits.from)) / 86_400_000);

  return (
    <section className="stack">
      <h1>{t('History')}</h1>
      {habits.routines.length === 0 && habits.past.length === 0 && <p className="muted">{t('No routines yet.')}</p>}
      {habits.routines.map((r) => (
        <article key={r.id} className="card stack" aria-label={r.name}>
          <h2>{r.name}</h2>
          <ul className="habits">
            {r.habits.map((h) => (
              <li key={h.id} className="habit">
                <div className="habit-head">
                  <span className="grow">{h.name}</span>
                  {h.of > 0 && <span className="habit-count">{t('{done} of {days}', { done: h.done, days: h.of })}</span>}
                </div>
                <div className="habit-days" role="img" aria-label={t('{habit}: done {done} of {days} days', { habit: h.name, done: h.done, days: h.of })}>
                  {weeks.map((days, w) => (
                    <span key={w} className="habit-week">
                      {days.map((day) => (
                        <Dot key={day} day={day} state={h.days[offset(day)] ?? ''} />
                      ))}
                    </span>
                  ))}
                </div>
              </li>
            ))}
          </ul>
        </article>
      ))}
      {habits.past.length > 0 && (
        <div className={`others past-habits${pastOpen ? ' open' : ''}`}>
          <button type="button" className="folded" aria-expanded={pastOpen} onClick={() => setPastOpen(!pastOpen)}>
            <span className="grow routine-name">{t('Past habits')}</span>
            <span className="count">{habits.past.length}</span>
            <Icon name="chevron" />
          </button>
          {pastOpen && (
            <ul>
              {habits.past.map((p) => (
                <li key={p.id}>
                  <span className="block">{p.name}</span>
                  <span className="muted small block">
                    {[p.routine, formatDays(p.from, p.to), duration(p.days)].filter(Boolean).join(' · ')}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </section>
  );
}

function Dot({ day, state }: { day: string; state: HabitDay }) {
  // Today not done yet looks like a day not done: it isn't counted until it's done.
  const kind = state === 'done' ? 'done' : state === 'missed' || state === 'today' ? 'missed' : '';
  return <span className={`habit-day ${kind}`} data-day={day} />;
}

/** How long a habit lasted: days, then weeks, then months. */
function duration(days: number): string {
  if (days < 14) return tn(days, '{n} day', '{n} days');
  if (days < 60) return tn(Math.round(days / 7), '{n} week', '{n} weeks');
  return tn(Math.round(days / 30), '{n} month', '{n} months');
}
