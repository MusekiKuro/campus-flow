import axios from 'axios';
import type { AdminMentorAnalyticsDTO, AdminMentorLoadDTO, Locale } from 'app/shared/api/campusflow';
import { ALL_TIME, periodParams, type PeriodSelection } from '../shared/analytics-period';
import { downloadCsvExport } from '../shared/csv-export';

const exportName = (extension: 'csv' | 'pdf', selection: PeriodSelection, lang: Locale) =>
  `department-analytics${selection.from && selection.to ? `-${selection.from}_${selection.to}` : ''}-${lang}.${extension}`;

export const adminAnalyticsApi = {
  mentors: async (signal?: AbortSignal, selection: PeriodSelection = ALL_TIME): Promise<AdminMentorAnalyticsDTO> =>
    (await axios.get<AdminMentorAnalyticsDTO>('api/admin/analytics/mentors', { params: periodParams(selection), signal })).data,
  exportGradesCsv: async (lang: Locale): Promise<void> =>
    downloadCsvExport('api/admin/exports/grades.csv', { lang }, `department-grades-${lang}.csv`),
  exportCsv: async (selection: PeriodSelection, lang: Locale): Promise<void> =>
    downloadCsvExport('api/admin/analytics/mentors.csv', { ...periodParams(selection), lang }, exportName('csv', selection, lang)),
  exportPdf: async (selection: PeriodSelection, lang: Locale): Promise<void> =>
    downloadCsvExport('api/admin/analytics/mentors.pdf', { ...periodParams(selection), lang }, exportName('pdf', selection, lang)),
};

export type MentorSortKey =
  | 'name'
  | 'assignedCount'
  | 'activeCount'
  | 'pendingReviewCount'
  | 'completedCount'
  | 'overdueCount'
  | 'problemCount'
  | 'initialMedian'
  | 'finalMedian'
  | 'averageScore';
export type SortDirection = 'asc' | 'desc';

const sortValue = (mentor: AdminMentorLoadDTO, key: MentorSortKey): number | string | undefined => {
  switch (key) {
    case 'name':
      return `${mentor.lastName} ${mentor.firstName}`.toLocaleLowerCase();
    case 'initialMedian':
      return mentor.initialReview.medianHours;
    case 'finalMedian':
      return mentor.finalReview.medianHours;
    case 'averageScore':
      return mentor.calibration.averageTotalScore;
    default:
      return mentor[key];
  }
};

/** Missing values (no reactions or evaluations yet) always sort last, whichever the direction. */
export const sortMentors = (mentors: AdminMentorLoadDTO[], key: MentorSortKey, direction: SortDirection): AdminMentorLoadDTO[] =>
  [...mentors].sort((left, right) => {
    const a = sortValue(left, key);
    const b = sortValue(right, key);
    if (a === undefined && b === undefined) return left.userId - right.userId;
    if (a === undefined) return 1;
    if (b === undefined) return -1;
    const order = typeof a === 'string' || typeof b === 'string' ? String(a).localeCompare(String(b)) : a - b;
    return (direction === 'asc' ? order : -order) || left.userId - right.userId;
  });
