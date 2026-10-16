import type { Locale } from 'app/shared/api/campusflow';
import en from '../../../../i18n/en/campusflow.json';
import ru from '../../../../i18n/ru/campusflow.json';
import kk from '../../../../i18n/kk/campusflow.json';

export const supportedLocales: Locale[] = ['kk', 'ru', 'en'];

export const localeNames: Record<Locale, string> = { kk: 'Қазақша', ru: 'Русский', en: 'English' };
const dictionaries = { kk: kk.campusflow, ru: ru.campusflow, en: en.campusflow };
export type MessageKey = keyof typeof en.campusflow;
export const message = (locale: Locale, key: MessageKey): string => dictionaries[locale][key];

const supported = (value: string): Locale | undefined => {
  const base = value.toLowerCase().split(/[-_]/)[0];
  return supportedLocales.find(locale => locale === base);
};

export const resolveLocale = (browserLanguages: string[], profileLocale?: Locale): Locale =>
  (profileLocale && supported(profileLocale)) || browserLanguages.map(supported).find(Boolean) || 'kk';

export const safeReturnUrl = (candidate: unknown): string => {
  if (typeof candidate !== 'string' || !candidate.startsWith('/') || candidate.startsWith('//') || candidate.includes('\\')) return '/';
  try {
    const url = new URL(candidate, window.location.origin);
    if (url.origin !== window.location.origin || url.pathname.startsWith('/login') || url.pathname.startsWith('/logout')) return '/';
    return `${url.pathname}${url.search}${url.hash}`;
  } catch {
    return '/';
  }
};

export const formatDate = (instant: string, locale: Locale): string =>
  locale === 'kk'
    ? `${new Intl.DateTimeFormat('en-GB', { day: '2-digit', month: '2-digit', year: 'numeric' })
        .format(new Date(instant))
        .replaceAll('/', '.')}, ${new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit' }).format(new Date(instant))}`
    : new Intl.DateTimeFormat(`${locale}-${locale === 'en' ? 'GB' : 'RU'}`, {
        dateStyle: 'medium',
        timeStyle: 'short',
      }).format(new Date(instant));

export const formatLocalDate = (value: string, locale: Locale): string => {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return value;
  const [, rawYear, rawMonth, rawDay] = match;
  const year = Number(rawYear);
  const month = Number(rawMonth);
  const day = Number(rawDay);
  const date = new Date(Date.UTC(year, month - 1, day, 12));
  if (date.getUTCFullYear() !== year || date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day) return value;
  if (locale === 'kk') return `${rawDay}.${rawMonth}.${rawYear}`;
  return new Intl.DateTimeFormat(`${locale}-${locale === 'en' ? 'GB' : 'RU'}`, { dateStyle: 'medium', timeZone: 'UTC' }).format(date);
};

export const formatNumber = (value: number, locale: Locale): string => new Intl.NumberFormat(locale).format(value);
