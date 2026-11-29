// History: the last five weeks of each routine as a calendar, and the items
// left undone most often. No streaks: what's useful is what to change.
import { useEffect, useState } from 'react';
import { api, cached, errorMessage, type DayResult, type History } from '../../api';
import { t } from '../../i18n';
import { formatDay, shiftDay, weekday, weekdayNames } from '../../days';

const WEEKS = 5;

export function HistoryPage() {
  const [history, setHistory] = useState<History | null>(() => cached.history(WEEKS * 7));
  const [error, setError] = useState('');

  useEffect(() => {
    api.history(WEEKS * 7).then(setHistory, (err) => setError(errorMessage(err)));
  }, []);

  if (!history) {
    return error ? <p role="alert" className="error">{error}</p> : <p className="muted">{t('Loading…')}</p>;
  }

  // Calendar rows run Monday to Sunday and end with the week of today.
  const lastSunday = shiftDay(history.to, 6 - weekday(history.to));
  const first = shiftDay(lastSunday, -(WEEKS * 7 - 1));
  const calendar = Array.from({ length: WEEKS * 7 }, (_, i) => shiftDay(first, i));
  const names = weekdayNames();

  return (
    <section className="stack">
      <h1>{t('History')}</h1>
      {history.routines.length === 0 && <p className="muted">{t('No routines yet.')}</p>}
      {history.routines.map((r) => {
        const byDay = new Map(r.days.map((d) => [d.day, d]));
        const past = r.days.filter((d) => d.day < history.to && !d.off && d.total > 0);
        const kept = past.filter((d) => d.done === d.total).length;
        return (
          <article key={r.id} className="card stack history" aria-label={r.name}>
            <header className="row">
              <h2 className="grow">{r.name}</h2>
              {past.length > 0 && (
                <span className="muted">{t('All done {kept} of {days} days', { kept, days: past.length })}</span>
              )}
            </header>
            <div className="calendar" role="group" aria-label={t('{routine}, last {weeks} weeks', { routine: r.name, weeks: WEEKS })}>
              {names.map((n, i) => (
                <span key={i} className="weekday" aria-hidden="true">
                  {n}
                </span>
              ))}
              {calendar.map((day) => (
                <Cell key={day} day={day} result={byDay.get(day)} today={day === history.to} future={day > history.to} />
              ))}
            </div>
            <p className="legend muted" aria-hidden="true">
              <span className="cell all" /> {t('all')} <span className="cell some" /> {t('some')}{' '}
              <span className="cell none" /> {t('none')} <span className="cell off" /> {t('not today')}
              {r.days.some((d) => d.rest) && (
                <>
                  {' '}
                  <span className="cell rest" /> {t('day off')}
                </>
              )}
            </p>
            {r.most_missed.length > 0 && (
              <div>
                <h3>{t('Missed most')}</h3>
                <ul className="missed">
                  {r.most_missed.map((m) => (
                    <li key={m.item_id} className="row">
                      <span className="grow">{m.name}</span>
                      <span className="muted">{t('{missed} of {days} days', { missed: m.missed, days: m.of })}</span>
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </article>
        );
      })}
    </section>
  );
}

function Cell({ day, result, today, future }: { day: string; result?: DayResult; today: boolean; future: boolean }) {
  let kind = future ? 'future' : 'empty';
  let label = formatDay(day);
  if (result && !future) {
    if (result.rest) {
      kind = 'rest';
      label += `: ${t('not on this day of the week')}`;
    } else if (result.off) {
      kind = 'off';
      label += `: ${t('not today')}`;
    } else if (result.total > 0) {
      kind = result.done === result.total ? 'all' : result.done > 0 ? 'some' : 'none';
      label += `: ${t('{done} of {total} done', { done: result.done, total: result.total })}`;
    }
  }
  return <span className={`cell ${kind}${today ? ' today' : ''}`} role="img" aria-label={label} title={label} />;
}
