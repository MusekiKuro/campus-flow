import type { CalendarEventDTO, Locale } from 'app/shared/api/campusflow';

export const ALMATY = 'Asia/Almaty';
/** Asia/Almaty has used a fixed +05:00 offset since 2024-03-01. */
const ALMATY_OFFSET = '+05:00';

const pad = (value: number): string => String(value).padStart(2, '0');

export const isoDate = (year: number, month0: number, day: number): string => {
  const date = new Date(Date.UTC(year, month0, day));
  return `${date.getUTCFullYear()}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())}`;
};

export const addDays = (iso: string, days: number): string => {
  const [year, month, day] = iso.split('-').map(Number);
  return isoDate(year, month - 1, day + days);
};

/** The current calendar date in Asia/Almaty, as YYYY-MM-DD. */
export const todayAlmaty = (now: Date = new Date()): string => {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: ALMATY, year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(
    now,
  );
  const get = (type: string) => parts.find(part => part.type === type)?.value ?? '';
  return `${get('year')}-${get('month')}-${get('day')}`;
};

export type MonthGrid = { year: number; month0: number; from: string; to: string; weeks: string[][] };

/** A Monday-first month grid padded to whole weeks. */
export const monthGrid = (year: number, month0: number): MonthGrid => {
  const first = new Date(Date.UTC(year, month0, 1));
  const lead = (first.getUTCDay() + 6) % 7;
  const daysInMonth = new Date(Date.UTC(year, month0 + 1, 0)).getUTCDate();
  const total = Math.ceil((lead + daysInMonth) / 7) * 7;
  const days: string[] = [];
  for (let index = 0; index < total; index += 1) days.push(isoDate(year, month0, 1 - lead + index));
  const weeks: string[][] = [];
  for (let index = 0; index < days.length; index += 7) weeks.push(days.slice(index, index + 7));
  return { year, month0, from: days[0], to: days[days.length - 1], weeks };
};

export const shiftMonth = (year: number, month0: number, delta: number): { year: number; month0: number } => {
  const date = new Date(Date.UTC(year, month0 + delta, 1));
  return { year: date.getUTCFullYear(), month0: date.getUTCMonth() };
};

export const groupByDate = (events: CalendarEventDTO[]): Record<string, CalendarEventDTO[]> => {
  const grouped: Record<string, CalendarEventDTO[]> = {};
  for (const event of events) (grouped[event.date] ??= []).push(event);
  return grouped;
};

export const formatTime = (instant: string, locale: Locale): string =>
  new Intl.DateTimeFormat(locale, { hour: '2-digit', minute: '2-digit', hour12: false, timeZone: ALMATY }).format(new Date(instant));

export const formatDateTime = (instant: string, locale: Locale): string =>
  new Intl.DateTimeFormat(locale, {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    timeZone: ALMATY,
  }).format(new Date(instant));

export const monthTitle = (year: number, month0: number, locale: Locale): string =>
  new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric', timeZone: 'UTC' }).format(new Date(Date.UTC(year, month0, 1)));

export const weekdayLabels = (locale: Locale): string[] =>
  Array.from({ length: 7 }, (_, index) =>
    new Intl.DateTimeFormat(locale, { weekday: 'short', timeZone: 'UTC' }).format(new Date(Date.UTC(2026, 0, 5 + index))),
  );

export const dayHeading = (iso: string, locale: Locale): string => {
  const [year, month, day] = iso.split('-').map(Number);
  return new Intl.DateTimeFormat(locale, { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' }).format(
    new Date(Date.UTC(year, month - 1, day)),
  );
};

/** `YYYY-MM-DDTHH:mm` entered in Asia/Almaty to a UTC instant. */
export const almatyLocalToInstant = (local: string): string => new Date(`${local}:00${ALMATY_OFFSET}`).toISOString();

export const addMinutes = (instant: string, minutes: number): string =>
  new Date(new Date(instant).getTime() + minutes * 60000).toISOString();

export const eventLink = (event: CalendarEventDTO): string => {
  if (event.type === 'TASK_DEADLINE') return `/projects/${event.projectId}/tasks`;
  if (event.type === 'MILESTONE_DEADLINE') return `/projects/${event.projectId}/milestones`;
  return `/projects/${event.projectId}/overview`;
};

/** Reads the stable API problem code from a failed axios request. */
export const problemCode = (error: unknown): string | undefined => {
  const data = (error as { response?: { data?: { code?: unknown } } } | undefined)?.response?.data;
  return typeof data?.code === 'string' ? data.code : undefined;
};
