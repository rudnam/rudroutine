// Days are the server's YYYY-MM-DD strings. They're worked on as UTC dates,
// so the device's time zone never moves them.
import { locale } from './language';

function parse(day: string): Date {
  return new Date(`${day}T00:00:00Z`);
}

export function shiftDay(day: string, by: number): string {
  const d = parse(day);
  d.setUTCDate(d.getUTCDate() + by);
  return d.toISOString().slice(0, 10);
}

/** e.g. "Sat 28 Nov" (or "11月28日(土)"). */
export function formatDay(day: string): string {
  return parse(day).toLocaleDateString(locale(), { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC' });
}

/** 0 for Monday … 6 for Sunday. */
export function weekday(day: string): number {
  return (parse(day).getUTCDay() + 6) % 7;
}

/** Short weekday names, Monday first. */
export function weekdayNames(): string[] {
  // 2024-01-01 was a Monday.
  return Array.from({ length: 7 }, (_, i) =>
    parse(shiftDay('2024-01-01', i)).toLocaleDateString(locale(), { weekday: 'narrow', timeZone: 'UTC' }),
  );
}

/** e.g. "Nov 15 – 20" (or "11月15日～20日"): a span of days, as short as the language writes it. */
export function formatDays(from: string, to: string): string {
  const f = new Intl.DateTimeFormat(locale(), { month: 'short', day: 'numeric', timeZone: 'UTC' });
  return from === to ? f.format(parse(from)) : f.formatRange(parse(from), parse(to));
}
