import type { Locale } from 'app/shared/api/campusflow';

/**
 * Reporting periods for analytics (ANALYTICS-02). Dates are calendar days in Asia/Almaty; the server attributes events by
 * the same day boundaries. "All time" is the default and sends no parameters.
 */
export type PeriodPreset = 'ALL' | 'YEAR' | 'AUTUMN' | 'SPRING' | 'CUSTOM';

export type PeriodSelection = { preset: PeriodPreset; from?: string; to?: string };

export const ALL_TIME: PeriodSelection = { preset: 'ALL' };

export const MAX_PERIOD_YEARS = 5;

const pad = (value: number) => String(value).padStart(2, '0');
const iso = (year: number, month: number, day: number) => `${year}-${pad(month)}-${pad(day)}`;

/** Today's calendar date in Asia/Almaty as YYYY-MM-DD. */
export const almatyToday = (now: Date = new Date()): string =>
  new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Almaty', year: 'numeric', month: '2-digit', day: '2-digit' }).format(now);

/** Range of a preset relative to `today` (YYYY-MM-DD, Almaty). Academic year: 1 September - 31 August. */
export const presetRange = (preset: PeriodPreset, today: string): { from: string; to: string } | undefined => {
  const [year, month] = today.split('-').map(Number);
  const startYear = month >= 9 ? year : year - 1;
  switch (preset) {
    case 'YEAR':
      return { from: iso(startYear, 9, 1), to: iso(startYear + 1, 8, 31) };
    case 'AUTUMN':
      return { from: iso(startYear, 9, 1), to: iso(startYear + 1, 1, 31) };
    case 'SPRING':
      return { from: iso(startYear + 1, 2, 1), to: iso(startYear + 1, 6, 30) };
    default:
      return undefined;
  }
};

export const selectionFor = (preset: PeriodPreset, today: string, current?: PeriodSelection): PeriodSelection => {
  if (preset === 'ALL') return ALL_TIME;
  if (preset === 'CUSTOM') return { preset, from: current?.from ?? presetRange('YEAR', today)?.from, to: current?.to ?? today };
  return { preset, ...presetRange(preset, today) };
};

export type PeriodError = 'incomplete' | 'order' | 'tooLong';

/** Mirrors the server rule: both bounds, from <= to, at most five years. */
export const validatePeriod = (from?: string, to?: string): PeriodError | undefined => {
  if (!from || !to) return 'incomplete';
  if (from > to) return 'order';
  const [year, month, day] = from.split('-').map(Number);
  const limit = iso(year + MAX_PERIOD_YEARS, month, day);
  const limitDate = new Date(`${limit}T00:00:00Z`);
  limitDate.setUTCDate(limitDate.getUTCDate() - 1);
  return to > limitDate.toISOString().slice(0, 10) ? 'tooLong' : undefined;
};

/** Query parameters for an applied selection; empty for all time. */
export const periodParams = (selection: PeriodSelection): { from?: string; to?: string } =>
  selection.preset === 'ALL' || !selection.from || !selection.to ? {} : { from: selection.from, to: selection.to };

export const periodKey = (selection: PeriodSelection): string => `${selection.from ?? ''}_${selection.to ?? ''}`;

/** Metrics where a smaller value is the better outcome (reaction times, risks, rejections). */
const LOWER_IS_BETTER = new Set([
  'overdueProjects',
  'atRiskProjects',
  'problemProjects',
  'initialReviewMedianHours',
  'finalReviewMedianHours',
  'medianReviewWaitHours',
  'initialRejectionRate',
  'reviewReturnRate',
]);

export type DeltaTone = 'good' | 'bad' | 'neutral';
export type DeltaView = { symbol: '↑' | '↓' | '='; tone: DeltaTone; text: string; direction: 'up' | 'down' | 'same' };

export const deltaView = (key: string, delta: number | undefined): DeltaView | undefined => {
  if (delta === undefined) return undefined;
  if (delta === 0) return { symbol: '=', tone: 'neutral', text: '0', direction: 'same' };
  const up = delta > 0;
  const better = LOWER_IS_BETTER.has(key) ? !up : up;
  return {
    symbol: up ? '↑' : '↓',
    tone: better ? 'good' : 'bad',
    text: `${up ? '+' : ''}${delta}`,
    direction: up ? 'up' : 'down',
  };
};

type PeriodCopy = {
  period: string;
  ALL: string;
  YEAR: string;
  AUTUMN: string;
  SPRING: string;
  CUSTOM: string;
  from: string;
  to: string;
  apply: string;
  incomplete: string;
  order: string;
  tooLong: string;
  compareTitle: string;
  comparedWith: string;
  current: string;
  previous: string;
  better: string;
  worse: string;
  same: string;
  noPrevious: string;
  csv: string;
  analyticsCsv: string;
  pdf: string;
  exporting: string;
  exportError: string;
  metrics: Record<string, string>;
};

const metrics = {
  en: {
    assignedProjects: 'Projects in period',
    completedProjects: 'Projects completed',
    initialReviewMedianHours: 'Initial review, median h',
    finalReviewMedianHours: 'Final review, median h',
    evaluatedCount: 'Evaluations',
    averageScore: 'Average score',
    totalProjects: 'Projects in period',
    atRiskProjects: 'At-risk projects',
    overdueProjects: 'Overdue projects',
    problemProjects: 'Problem projects',
    initialRejectionRate: 'Initial rejection rate, %',
    reviewReturnRate: 'Returned from final review, %',
    medianReviewWaitHours: 'Final review wait, median h',
    tasksCreated: 'Tasks created',
    tasksDone: 'Tasks done',
    milestonesCompleted: 'Milestones completed',
    averageTotalScore: 'Average total score',
    medianTotalScore: 'Median total score',
  },
  ru: {
    assignedProjects: 'Проектов в периоде',
    completedProjects: 'Завершено проектов',
    initialReviewMedianHours: 'Первичная проверка, медиана, ч',
    finalReviewMedianHours: 'Итоговая проверка, медиана, ч',
    evaluatedCount: 'Оценок выставлено',
    averageScore: 'Средний балл',
    totalProjects: 'Проектов в периоде',
    atRiskProjects: 'Проекты в риске',
    overdueProjects: 'Просроченные проекты',
    problemProjects: 'Проблемные проекты',
    initialRejectionRate: 'Отклонено при первичной проверке, %',
    reviewReturnRate: 'Возвращено с итоговой проверки, %',
    medianReviewWaitHours: 'Ожидание итоговой проверки, медиана, ч',
    tasksCreated: 'Создано задач',
    tasksDone: 'Выполнено задач',
    milestonesCompleted: 'Завершено этапов',
    averageTotalScore: 'Средний итоговый балл',
    medianTotalScore: 'Медианный итоговый балл',
  },
  kk: {
    assignedProjects: 'Кезеңдегі жобалар',
    completedProjects: 'Аяқталған жобалар',
    initialReviewMedianHours: 'Бастапқы тексеру, медиана, сағ',
    finalReviewMedianHours: 'Қорытынды тексеру, медиана, сағ',
    evaluatedCount: 'Қойылған бағалар',
    averageScore: 'Орташа балл',
    totalProjects: 'Кезеңдегі жобалар',
    atRiskProjects: 'Тәуекелдегі жобалар',
    overdueProjects: 'Мерзімі өткен жобалар',
    problemProjects: 'Мәселелі жобалар',
    initialRejectionRate: 'Бастапқы тексеруде қабылданбаған, %',
    reviewReturnRate: 'Қорытынды тексеруден қайтарылған, %',
    medianReviewWaitHours: 'Қорытынды тексеруді күту, медиана, сағ',
    tasksCreated: 'Құрылған тапсырмалар',
    tasksDone: 'Орындалған тапсырмалар',
    milestonesCompleted: 'Аяқталған кезеңдер',
    averageTotalScore: 'Орташа қорытынды балл',
    medianTotalScore: 'Қорытынды баллдың медианасы',
  },
} satisfies Record<Locale, Record<string, string>>;

const copy: Record<Locale, PeriodCopy> = {
  en: {
    period: 'Period',
    ALL: 'All time',
    YEAR: 'Current academic year',
    AUTUMN: 'Autumn semester',
    SPRING: 'Spring semester',
    CUSTOM: 'Custom range',
    from: 'From',
    to: 'To',
    apply: 'Apply',
    incomplete: 'Choose both dates.',
    order: 'The start date must not be after the end date.',
    tooLong: 'The range can be at most 5 years.',
    compareTitle: 'Compared with the previous period',
    comparedWith: 'Previous period: {from} - {to}',
    current: 'Now',
    previous: 'Before',
    better: 'improved by {value}',
    worse: 'worsened by {value}',
    same: 'unchanged',
    noPrevious: 'no comparison data',
    csv: 'CSV',
    analyticsCsv: 'Analytics CSV',
    pdf: 'PDF',
    exporting: 'Preparing…',
    exportError: 'The export could not be downloaded.',
    metrics: metrics.en,
  },
  ru: {
    period: 'Период',
    ALL: 'Всё время',
    YEAR: 'Текущий учебный год',
    AUTUMN: 'Осенний семестр',
    SPRING: 'Весенний семестр',
    CUSTOM: 'Произвольный диапазон',
    from: 'С',
    to: 'По',
    apply: 'Применить',
    incomplete: 'Укажите обе даты.',
    order: 'Дата начала не может быть позже даты окончания.',
    tooLong: 'Диапазон не может быть больше 5 лет.',
    compareTitle: 'Сравнение с предыдущим периодом',
    comparedWith: 'Предыдущий период: {from} - {to}',
    current: 'Сейчас',
    previous: 'Было',
    better: 'улучшение на {value}',
    worse: 'ухудшение на {value}',
    same: 'без изменений',
    noPrevious: 'нет данных для сравнения',
    csv: 'CSV',
    analyticsCsv: 'Аналитика CSV',
    pdf: 'PDF',
    exporting: 'Подготовка…',
    exportError: 'Не удалось скачать выгрузку.',
    metrics: metrics.ru,
  },
  kk: {
    period: 'Кезең',
    ALL: 'Барлық уақыт',
    YEAR: 'Ағымдағы оқу жылы',
    AUTUMN: 'Күзгі семестр',
    SPRING: 'Көктемгі семестр',
    CUSTOM: 'Еркін аралық',
    from: 'Бастап',
    to: 'Дейін',
    apply: 'Қолдану',
    incomplete: 'Екі күнді де таңдаңыз.',
    order: 'Басталу күні аяқталу күнінен кеш болмауы керек.',
    tooLong: 'Аралық 5 жылдан аспауы керек.',
    compareTitle: 'Алдыңғы кезеңмен салыстыру',
    comparedWith: 'Алдыңғы кезең: {from} - {to}',
    current: 'Қазір',
    previous: 'Бұрын',
    better: '{value} жақсарды',
    worse: '{value} нашарлады',
    same: 'өзгермеген',
    noPrevious: 'салыстыру деректері жоқ',
    csv: 'CSV',
    analyticsCsv: 'Аналитика CSV',
    pdf: 'PDF',
    exporting: 'Дайындалуда…',
    exportError: 'Жүктеп алу мүмкін болмады.',
    metrics: metrics.kk,
  },
};

export const periodText = (locale: Locale): PeriodCopy => copy[locale];

/** Screen-reader sentence for a delta: states the metric, the change and whether it is an improvement. */
export const deltaSentence = (locale: Locale, key: string, delta: number | undefined): string => {
  const t = copy[locale];
  const view = deltaView(key, delta);
  const name = t.metrics[key] ?? key;
  if (!view) return `${name}: ${t.noPrevious}`;
  if (view.direction === 'same') return `${name}: ${t.same}`;
  const value = String(Math.abs(delta ?? 0));
  return `${name}: ${(view.tone === 'good' ? t.better : t.worse).replace('{value}', value)}`;
};
