// The days of the week a routine is on, as the API writes them: 1 (Monday)
// to 7 (Sunday).
import { t } from '../../i18n';
import { locale } from '../../language';

export const everyDay = [1, 2, 3, 4, 5, 6, 7];

/** A day of the week's name in the language in use. 2024-01-01 was a Monday. */
export function weekdayName(day: number, width: 'narrow' | 'short' | 'long'): string {
  return new Intl.DateTimeFormat(locale(), { weekday: width, timeZone: 'UTC' }).format(new Date(Date.UTC(2024, 0, day)));
}

/** "Every day", "Weekdays", "Weekends", or the days: "Mon, Wed, Fri". */
export function daysSummary(days: number[]): string {
  const key = [...days].sort((a, b) => a - b).join();
  if (key === everyDay.join()) return t('Every day');
  if (key === '1,2,3,4,5') return t('Weekdays');
  if (key === '6,7') return t('Weekends');
  return [...days].sort((a, b) => a - b).map((d) => weekdayName(d, 'short')).join(', ');
}

/** Seven toggles, Monday first. The last day on can't be turned off. */
export function WeekdayPicker({ value, onChange }: { value: number[]; onChange: (days: number[]) => void }) {
  return (
    <div className="weekdays" role="group" aria-label={t('Days of the week')}>
      {everyDay.map((d) => {
        const on = value.includes(d);
        return (
          <button
            key={d}
            type="button"
            className={on ? 'on' : undefined}
            aria-pressed={on}
            aria-label={weekdayName(d, 'long')}
            title={weekdayName(d, 'long')}
            onClick={() => {
              if (on && value.length === 1) return;
              onChange(on ? value.filter((x) => x !== d) : [...value, d].sort((a, b) => a - b));
            }}
          >
            {weekdayName(d, 'narrow')}
          </button>
        );
      })}
    </div>
  );
}
