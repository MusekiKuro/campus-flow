import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { AdminMentorAnalyticsDTO, AdminMentorLoadDTO, Locale } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { ALL_TIME, periodText, type PeriodSelection } from '../shared/analytics-period';
import { formatDate, message } from '../shared/locale';
import { ComparisonStrip, PeriodSelector } from '../shared/period-controls';
import { adminAnalyticsApi, sortMentors, type MentorSortKey, type SortDirection } from './admin-analytics-api';
import { analyticsText, type AnalyticsCopyKey } from './admin-analytics-copy';
import './admin.scss';

type Column = { key: MentorSortKey; label: AnalyticsCopyKey; numeric: boolean };
const columns: Column[] = [
  { key: 'name', label: 'mentor', numeric: false },
  { key: 'assignedCount', label: 'assigned', numeric: true },
  { key: 'activeCount', label: 'active', numeric: true },
  { key: 'pendingReviewCount', label: 'pendingReview', numeric: true },
  { key: 'completedCount', label: 'completed', numeric: true },
  { key: 'overdueCount', label: 'overdue', numeric: true },
  { key: 'problemCount', label: 'problems', numeric: true },
  { key: 'initialMedian', label: 'initialMedian', numeric: true },
  { key: 'finalMedian', label: 'finalMedian', numeric: true },
  { key: 'averageScore', label: 'averageScore', numeric: true },
];

const categoryName = (category: { nameKk: string; nameRu: string; nameEn: string }, locale: Locale) =>
  locale === 'kk' ? category.nameKk : locale === 'ru' ? category.nameRu : category.nameEn;

const number = (value: number | undefined, locale: Locale) =>
  value === undefined ? analyticsText(locale, 'noData') : new Intl.NumberFormat(`${locale}-${locale === 'en' ? 'GB' : 'RU'}`).format(value);

export const AdminAnalytics = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const [exportError, setExportError] = useState(false);
  const [data, setData] = useState<AdminMentorAnalyticsDTO>();
  const [state, setState] = useState<State>('loading');
  const [selection, setSelection] = useState<PeriodSelection>(ALL_TIME);
  const [exporting, setExporting] = useState<'csv' | 'pdf'>();
  const [exportFailed, setExportFailed] = useState(false);
  const [sort, setSort] = useState<{ key: MentorSortKey; direction: SortDirection }>({ key: 'name', direction: 'asc' });
  const t = (key: AnalyticsCopyKey, values?: Record<string, string | number>) => analyticsText(locale, key, values);

  const load = useCallback(async () => {
    setState('loading');
    try {
      setData(await adminAnalyticsApi.mentors(undefined, selection));
      setState('ready');
    } catch (error) {
      setData(undefined);
      setState(requestState(error));
    }
  }, [selection]);
  useEffect(() => {
    void load();
  }, [load, accountId]);

  const download = async (kind: 'csv' | 'pdf') => {
    if (exporting) return;
    setExporting(kind);
    setExportFailed(false);
    try {
      await (kind === 'csv' ? adminAnalyticsApi.exportCsv(selection, locale) : adminAnalyticsApi.exportPdf(selection, locale));
    } catch {
      setExportFailed(true);
    } finally {
      setExporting(undefined);
    }
  };

  const rows = useMemo(() => (data ? sortMentors(data.mentors, sort.key, sort.direction) : []), [data, sort]);
  const toggleSort = (key: MentorSortKey) =>
    setSort(current => ({ key, direction: current.key === key && current.direction === 'asc' ? 'desc' : 'asc' }));
  const cell = (mentor: AdminMentorLoadDTO, key: MentorSortKey): React.ReactNode => {
    switch (key) {
      case 'name':
        return `${mentor.firstName} ${mentor.lastName}`.trim();
      case 'initialMedian':
        return number(mentor.initialReview.medianHours, locale);
      case 'finalMedian':
        return number(mentor.finalReview.medianHours, locale);
      case 'averageScore':
        return (
          <>
            {number(mentor.calibration.averageTotalScore, locale)}
            {mentor.calibration.evaluatedCount > 0 && !mentor.calibration.sufficientSample && (
              <small className="cf-analytics-flag" title={t('smallSample', { min: data?.calibrationMinSample ?? 3 })}>
                {' '}
                *
              </small>
            )}
          </>
        );
      default:
        return number(mentor[key], locale);
    }
  };

  return (
    <section className="cf-page cf-admin cf-admin-analytics">
      <header className="cf-admin-head">
        <h1>
          <CfIcon name="grid" size={28} />
          {t('title')}
        </h1>
      </header>
      {role === 'HEAD' && (
        <p className="cf-admin-readonly" role="note">
          {message(locale, 'headReadOnlyNotice')}{' '}
          <button
            type="button"
            onClick={() => {
              setExportError(false);
              adminAnalyticsApi.exportGradesCsv(locale).catch(() => setExportError(true));
            }}
          >
            {message(locale, 'headExportGrades')}
          </button>
        </p>
      )}
      {exportError && <p role="alert">{message(locale, 'exportGradesError')}</p>}
      <p>{t('intro')}</p>
      <div className="cf-admin-period-bar">
        <PeriodSelector locale={locale} value={selection} onApply={setSelection} />
        <div className="cf-period-exports">
          <button type="button" disabled={exporting !== undefined} onClick={() => void download('csv')}>
            {exporting === 'csv' ? periodText(locale).exporting : periodText(locale).csv}
          </button>
          <button type="button" disabled={exporting !== undefined} onClick={() => void download('pdf')}>
            {exporting === 'pdf' ? periodText(locale).exporting : periodText(locale).pdf}
          </button>
        </div>
      </div>
      {exportFailed && <p role="alert">{periodText(locale).exportError}</p>}
      {state === 'loading' && <p role="status">{t('loading')}</p>}
      {(state === 'error' || state === 'denied' || state === 'expired' || state === 'conflict' || state === 'unknown') && (
        <p role="alert">
          {t(state === 'denied' ? 'denied' : 'error')}{' '}
          {state !== 'denied' && (
            <button type="button" onClick={() => void load()}>
              {t('retry')}
            </button>
          )}
        </p>
      )}
      {state === 'ready' && data && (
        <>
          <p>{t('generated', { date: formatDate(data.generatedAt, locale) })}</p>
          <ComparisonStrip locale={locale} comparison={data.comparison} />
          {data.departmentAverageScore !== undefined && (
            <p>{t('departmentAverage', { score: number(data.departmentAverageScore, locale) })}</p>
          )}
          <h2>{t('mentorsHeading')}</h2>
          {rows.length === 0 ? (
            <p>{t('noMentors')}</p>
          ) : (
            <div className="cf-admin-table-wrap">
              <table aria-label={t('mentorsHeading')}>
                <thead>
                  <tr>
                    {columns.map(column => (
                      <th
                        key={column.key}
                        scope="col"
                        aria-sort={sort.key === column.key ? (sort.direction === 'asc' ? 'ascending' : 'descending') : 'none'}
                      >
                        <button type="button" aria-label={t('sortBy', { column: t(column.label) })} onClick={() => toggleSort(column.key)}>
                          {t(column.label)}
                          {sort.key === column.key ? (sort.direction === 'asc' ? ' ▲' : ' ▼') : ''}
                        </button>
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {rows.map(mentor => (
                    <tr key={mentor.userId}>
                      {columns.map(column => (
                        <td key={column.key}>{cell(mentor, column.key)}</td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          {role === 'HEAD' && rows.length > 0 && (
            <>
              <h2>{message(locale, 'headMentorAnalyticsHeading')}</h2>
              <ul className="cf-admin-mentor-links">
                {rows.map(mentor => (
                  <li key={mentor.userId}>
                    <Link to={`/head/mentors/${mentor.userId}/analytics`}>
                      {message(locale, 'headMentorAnalyticsLink')}: {`${mentor.firstName} ${mentor.lastName}`.trim()}
                    </Link>
                  </li>
                ))}
              </ul>
            </>
          )}
          {rows.some(mentor => mentor.calibration.evaluatedCount > 0 || mentor.initialReview.sampleCount > 0) && (
            <details className="cf-analytics-details">
              <summary>{t('details')}</summary>
              <ul>
                {rows.map(mentor => (
                  <li key={mentor.userId}>
                    <strong>{`${mentor.firstName} ${mentor.lastName}`.trim()}</strong>
                    <div>
                      {t('initialAverage', {
                        mean: number(mentor.initialReview.averageHours, locale),
                        count: mentor.initialReview.sampleCount,
                      })}
                    </div>
                    <div>
                      {t('finalAverage', { mean: number(mentor.finalReview.averageHours, locale), count: mentor.finalReview.sampleCount })}
                    </div>
                    <div>
                      {t('evaluated', { count: mentor.calibration.evaluatedCount })}
                      {mentor.calibration.evaluatedCount > 0 &&
                        ` · ${t('rubric')}: ${t('idea')} ${number(mentor.calibration.ideaPercent, locale)}%, ${t('implementation')} ${number(
                          mentor.calibration.implementationPercent,
                          locale,
                        )}%, ${t('taskScore')} ${number(mentor.calibration.taskPercent, locale)}%, ${t('technical')} ${number(
                          mentor.calibration.technicalPercent,
                          locale,
                        )}%, ${t('presentation')} ${number(mentor.calibration.presentationPercent, locale)}%`}
                    </div>
                    {mentor.calibration.evaluatedCount > 0 && !mentor.calibration.sufficientSample && (
                      <small>{t('smallSample', { min: data.calibrationMinSample })}</small>
                    )}
                  </li>
                ))}
              </ul>
            </details>
          )}
          <h2>{t('categoriesHeading')}</h2>
          {data.categories.length === 0 ? (
            <p>{t('noCategories')}</p>
          ) : (
            <div className="cf-admin-table-wrap">
              <table aria-label={t('categoriesHeading')}>
                <thead>
                  <tr>
                    <th scope="col">{t('category')}</th>
                    <th scope="col">{t('submitted')}</th>
                    <th scope="col">{t('inProgress')}</th>
                    <th scope="col">{t('completed')}</th>
                  </tr>
                </thead>
                <tbody>
                  {data.categories.map(category => (
                    <tr key={category.categoryId}>
                      <td>{categoryName(category, locale)}</td>
                      <td>{category.submittedCount}</td>
                      <td>{category.inProgressCount}</td>
                      <td>{category.completedCount}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  );
};
