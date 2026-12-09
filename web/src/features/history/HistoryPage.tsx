// History: each habit (an item, followed if it moved to another routine) as
// a line of its last five weeks (four on a phone), and the habits taken
// out, folded away at the end. Two marks only: done, and not done. A day nothing was expected
// (before the habit began, a day off, "not today") is empty, and past days
// show as they were, whatever changed since. No streaks, no scores for what
// was dropped: what's useful is what to change. A habit opens its whole
// history (HabitPage).
import { useEffect, useState } from 'react';
import { api, cached, errorMessage, type HabitDay, type Habits } from '../../api';
import { Icon } from '../../components/Icon';
import { href } from '../../router';
import { t, tn } from '../../i18n';
import { formatDays, shiftDay } from '../../days';

const WEEKS = 5;
// A phone has room for four weeks of dots with space between them, not five.
const narrow = '(max-width: 520px)';

export function HistoryPage() {
  const [habits, setHabits] = useState<Habits | null>(() => cached.habits(WEEKS * 7));
  const [error, setError] = useState('');
  const [pastOpen, setPastOpen] = useState(false);
  const [shown, setShown] = useState(() => (matchMedia(narrow).matches ? WEEKS - 1 : WEEKS));

  useEffect(() => {
    const m = matchMedia(narrow);
    const update = () => setShown(m.matches ? WEEKS - 1 : WEEKS);
    m.addEventListener('change', update);
    return () => m.removeEventListener('change', update);
  }, []);

  useEffect(() => {
    api.habits(WEEKS * 7).then(setHabits, (err) => setError(errorMessage(err)));
  }, []);

  if (!habits) {
    return error ? (
      <p role="alert" className="error">
        {error}
      </p>
    ) : (
      <p className="muted">{t('Loading…')}</p>
    );
  }

  // The days shown, in one evenly spaced row: the last weeks' worth, up to
  // today. Until there's that much history, the row starts on its first day
  // instead and fills in to the right (days after today show as nothing).
  const starts = habits.routines.flatMap((r) => r.habits.map((h) => h.days.findIndex((d) => d !== ''))).filter((i) => i >= 0);
  const back = shiftDay(habits.to, 1 - shown * 7);
  const earliest = starts.length ? shiftDay(habits.from, Math.min(...starts)) : back;
  const first = earliest > back ? earliest : back;
  const days = Array.from({ length: shown * 7 }, (_, d) => shiftDay(first, d));
  const offset = (day: string) => Math.round((Date.parse(day) - Date.parse(habits.from)) / 86_400_000);
  // Counted over the days shown (as the server counts: done, of done or missed).
  const count = (states: HabitDay[]) => {
    const seen = days.map((day) => states[offset(day)] ?? '');
    const done = seen.filter((d) => d === 'done').length;
    return { done, of: done + seen.filter((d) => d === 'missed').length };
  };

  return (
    <section className="stack history">
      <h1>{t('History')}</h1>
      {habits.routines.length === 0 && habits.past.length === 0 && <p className="muted">{t('No routines yet.')}</p>}
      {habits.routines.map((r) => (
        <article key={r.id} className="card stack" aria-label={r.name}>
          <h2>{r.name}</h2>
          <ul className="habits">
            {r.habits.map((h) => {
              const { done, of } = count(h.days);
              return (
                <li key={h.id}>
                  <a className="habit" href={href('history', { habit: h.id })}>
                    <div className="habit-head">
                      <span className="grow">{h.name}</span>
                      {of > 0 && <span className="habit-count">{t('{done} of {days}', { done, days: of })}</span>}
                    </div>
                    <div
                      className="habit-days"
                      role="img"
                      aria-label={t('{habit}: done {done} of {days} days', {
                        habit: h.name,
                        done,
                        days: of,
                      })}
                    >
                      {days.map((day) => (
                        <Dot key={day} day={day} state={h.days[offset(day)] ?? ''} />
                      ))}
                    </div>
                  </a>
                </li>
              );
            })}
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
                  <span className="muted small block">{[p.routine, formatDays(p.from, p.to), duration(p.days)].filter(Boolean).join(' · ')}</span>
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
