import React, { useState } from 'react';
import type { Locale, MentorPipelineAnalyticsDTO, ProjectStageFunnelDTO, WeeklyVelocityPointDTO } from 'app/shared/api/campusflow';
import { formatLocalDate, formatNumber, message, type MessageKey } from '../shared/locale';

const funnelStatuses: (keyof ProjectStageFunnelDTO)[] = [
  'DRAFT',
  'SUBMITTED',
  'APPROVED',
  'REJECTED',
  'IN_PROGRESS',
  'REVIEW',
  'COMPLETED',
];

const chartCopy = {
  kk: {
    funnelTitle: 'Жоба күйлерінің воронкасы',
    funnelAria: 'Жоба сатылары бойынша үлестірім диаграммасы',
    rejectionRate: 'Бастапқы қайтару үлесі',
    returnRate: 'Қорытынды қайтару үлесі',
    medianWait: 'Орташа күту уақыты',
    hours: 'сағ',
    noWait: '—',
    stage: 'Кезең',
    count: 'Жоба саны',
    showTable: 'Кестені көрсету',
    hideTable: 'Кестені жасыру',
    velocityTitle: 'Апталық орындалу қарқыны',
    velocityAria: 'Апталар бойынша тапсырмалар мен кезеңдер динамикасы',
    week: 'Апта',
    tasksCreated: 'Құрылған тапсырмалар',
    tasksDone: 'Аяқталған тапсырмалар',
    milestonesCompleted: 'Жабылған кезеңдер',
    noVelocity: 'Таңдалған кезеңде белсенділік деректері жоқ.',
  },
  ru: {
    funnelTitle: 'Воронка статусов проектов',
    funnelAria: 'Диаграмма распределения проектов по стадиям',
    rejectionRate: 'Доля первичных отклонений',
    returnRate: 'Доля возвратов с проверки',
    medianWait: 'Медиана ожидания проверки',
    hours: 'ч',
    noWait: '—',
    stage: 'Стадия',
    count: 'Проектов',
    showTable: 'Показать таблицу',
    hideTable: 'Скрыть таблицу',
    velocityTitle: 'Понедельный темп работы',
    velocityAria: 'Диаграмма недельного темпа задач и этапов',
    week: 'Неделя',
    tasksCreated: 'Создано задач',
    tasksDone: 'Выполнено задач',
    milestonesCompleted: 'Закрыто этапов',
    noVelocity: 'За выбранный период нет данных об активности.',
  },
  en: {
    funnelTitle: 'Project stage funnel',
    funnelAria: 'Horizontal bar chart of projects by stage',
    rejectionRate: 'Initial rejection rate',
    returnRate: 'Review return rate',
    medianWait: 'Median review wait',
    hours: 'h',
    noWait: '—',
    stage: 'Stage',
    count: 'Projects',
    showTable: 'Show data table',
    hideTable: 'Hide data table',
    velocityTitle: 'Weekly velocity',
    velocityAria: 'Grouped bar chart of weekly tasks and milestones',
    week: 'Week starting',
    tasksCreated: 'Tasks created',
    tasksDone: 'Tasks done',
    milestonesCompleted: 'Milestones completed',
    noVelocity: 'No activity recorded for the selected period.',
  },
} as const;

const formatPercent = (rate: number, locale: Locale): string => `${formatNumber(Math.round(rate * 1000) / 10, locale)}%`;

export const PipelineFunnelChart = ({ analytics, locale }: { analytics: MentorPipelineAnalyticsDTO; locale: Locale }) => {
  const [showTable, setShowTable] = useState(false);
  const t = chartCopy[locale];
  const entries = funnelStatuses.map(status => ({
    status,
    label: message(locale, `projectStatus${status}` as MessageKey),
    count: analytics.stageFunnel[status] ?? 0,
  }));
  const maxCount = Math.max(1, ...entries.map(item => item.count));
  const rowHeight = 32;
  const labelWidth = 175;
  const barMaxWidth = 380;
  const svgHeight = entries.length * rowHeight + 24;

  return (
    <section className="cf-analytics-card" aria-labelledby="cf-funnel-heading">
      <header className="cf-analytics-card-head">
        <h2 id="cf-funnel-heading">{t.funnelTitle}</h2>
        <button type="button" className="cf-analytics-toggle" aria-expanded={showTable} onClick={() => setShowTable(value => !value)}>
          {showTable ? t.hideTable : t.showTable}
        </button>
      </header>
      <dl className="cf-analytics-conversion">
        <div>
          <dt>{t.rejectionRate}</dt>
          <dd>{formatPercent(analytics.initialRejectionRate, locale)}</dd>
        </div>
        <div>
          <dt>{t.returnRate}</dt>
          <dd>{formatPercent(analytics.reviewReturnRate, locale)}</dd>
        </div>
        <div>
          <dt>{t.medianWait}</dt>
          <dd>
            {analytics.medianReviewWaitHours !== undefined
              ? `${formatNumber(Math.round(analytics.medianReviewWaitHours * 10) / 10, locale)} ${t.hours}`
              : t.noWait}
          </dd>
        </div>
      </dl>
      <div className="cf-analytics-chart-wrap">
        <svg className="cf-analytics-svg" viewBox={`0 0 640 ${svgHeight}`} role="img" aria-label={t.funnelAria}>
          <title>{t.funnelTitle}</title>
          {entries.map((item, index) => {
            const y = 12 + index * rowHeight;
            const width = item.count > 0 ? Math.max(6, Math.round((item.count / maxCount) * barMaxWidth)) : 0;
            const fill = item.status === 'REJECTED' ? '#991b1b' : item.status === 'COMPLETED' ? '#1f2937' : '#002FA7';
            return (
              <g key={item.status} transform={`translate(0, ${y})`}>
                <text x={0} y={16} className="cf-svg-label">
                  {item.label}
                </text>
                <rect x={labelWidth} y={2} width={barMaxWidth} height={20} rx={2} fill="#f3f4f6" />
                {width > 0 && <rect x={labelWidth} y={2} width={width} height={20} rx={2} fill={fill} />}
                <text x={labelWidth + barMaxWidth + 12} y={16} className="cf-svg-value">
                  {formatNumber(item.count, locale)}
                </text>
              </g>
            );
          })}
        </svg>
      </div>
      <div className={showTable ? 'cf-analytics-table-wrap' : 'cf-sr-only'}>
        <table className="cf-analytics-table">
          <caption>{t.funnelTitle}</caption>
          <thead>
            <tr>
              <th scope="col">{t.stage}</th>
              <th scope="col">{t.count}</th>
            </tr>
          </thead>
          <tbody>
            {entries.map(item => (
              <tr key={item.status}>
                <th scope="row">{item.label}</th>
                <td>{formatNumber(item.count, locale)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
};

export const WeeklyVelocityChart = ({ points, locale }: { points: WeeklyVelocityPointDTO[]; locale: Locale }) => {
  const [showTable, setShowTable] = useState(false);
  const t = chartCopy[locale];
  const hasAnyActivity = points.some(point => point.tasksCreated > 0 || point.tasksDone > 0 || point.milestonesCompleted > 0);
  const maxVal = Math.max(1, ...points.flatMap(point => [point.tasksCreated, point.tasksDone, point.milestonesCompleted]));
  const plotLeft = 40;
  const plotTop = 16;
  const plotWidth = 580;
  const plotHeight = 160;
  const groupWidth = points.length > 0 ? plotWidth / points.length : plotWidth;
  const barWidth = Math.max(4, Math.min(14, (groupWidth - 10) / 3));

  return (
    <section className="cf-analytics-card" aria-labelledby="cf-velocity-heading">
      <header className="cf-analytics-card-head">
        <h2 id="cf-velocity-heading">{t.velocityTitle}</h2>
        <button type="button" className="cf-analytics-toggle" aria-expanded={showTable} onClick={() => setShowTable(value => !value)}>
          {showTable ? t.hideTable : t.showTable}
        </button>
      </header>
      <ul className="cf-analytics-legend" aria-hidden="true">
        <li>
          <span className="cf-legend-swatch cf-legend-created" />
          {t.tasksCreated}
        </li>
        <li>
          <span className="cf-legend-swatch cf-legend-done" />
          {t.tasksDone}
        </li>
        <li>
          <span className="cf-legend-swatch cf-legend-milestones" />
          {t.milestonesCompleted}
        </li>
      </ul>
      {points.length === 0 || !hasAnyActivity ? (
        <p className="cf-analytics-empty">{t.noVelocity}</p>
      ) : (
        <div className="cf-analytics-chart-wrap">
          <svg className="cf-analytics-svg" viewBox="0 0 640 230" role="img" aria-label={t.velocityAria}>
            <title>{t.velocityTitle}</title>
            <line x1={plotLeft} y1={plotTop} x2={plotLeft} y2={plotTop + plotHeight} stroke="#d1d5db" />
            <line x1={plotLeft} y1={plotTop + plotHeight} x2={plotLeft + plotWidth} y2={plotTop + plotHeight} stroke="#d1d5db" />
            <text x={plotLeft - 6} y={plotTop + 10} textAnchor="end" className="cf-svg-axis">
              {formatNumber(maxVal, locale)}
            </text>
            <text x={plotLeft - 6} y={plotTop + plotHeight} textAnchor="end" className="cf-svg-axis">
              0
            </text>
            {points.map((point, index) => {
              const xBase = plotLeft + index * groupWidth + (groupWidth - barWidth * 3 - 4) / 2;
              const hCreated = Math.round((point.tasksCreated / maxVal) * plotHeight);
              const hDone = Math.round((point.tasksDone / maxVal) * plotHeight);
              const hMilestones = Math.round((point.milestonesCompleted / maxVal) * plotHeight);
              return (
                <g key={point.weekStart}>
                  <rect x={xBase} y={plotTop + plotHeight - hCreated} width={barWidth} height={hCreated} fill="#002FA7" rx={1} />
                  <rect x={xBase + barWidth + 2} y={plotTop + plotHeight - hDone} width={barWidth} height={hDone} fill="#4b5563" rx={1} />
                  <rect
                    x={xBase + (barWidth + 2) * 2}
                    y={plotTop + plotHeight - hMilestones}
                    width={barWidth}
                    height={hMilestones}
                    fill="#9ca3af"
                    rx={1}
                  />
                  <text
                    x={plotLeft + index * groupWidth + groupWidth / 2}
                    y={plotTop + plotHeight + 18}
                    textAnchor="middle"
                    className="cf-svg-axis"
                  >
                    {point.weekStart.slice(5)}
                  </text>
                </g>
              );
            })}
          </svg>
        </div>
      )}
      <div className={showTable ? 'cf-analytics-table-wrap' : 'cf-sr-only'}>
        <table className="cf-analytics-table">
          <caption>{t.velocityTitle}</caption>
          <thead>
            <tr>
              <th scope="col">{t.week}</th>
              <th scope="col">{t.tasksCreated}</th>
              <th scope="col">{t.tasksDone}</th>
              <th scope="col">{t.milestonesCompleted}</th>
            </tr>
          </thead>
          <tbody>
            {points.map(point => (
              <tr key={point.weekStart}>
                <th scope="row">{formatLocalDate(point.weekStart, locale)}</th>
                <td>{formatNumber(point.tasksCreated, locale)}</td>
                <td>{formatNumber(point.tasksDone, locale)}</td>
                <td>{formatNumber(point.milestonesCompleted, locale)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
};
