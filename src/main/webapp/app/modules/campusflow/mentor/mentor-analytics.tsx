import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type {
  CategoryDTO,
  Locale,
  MentorAnalyticsOverviewDTO,
  MentorPipelineAnalyticsDTO,
  MentorProjectHealthDTO,
  MentorRiskReason,
  MentorRubricAnalyticsDTO,
} from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { ALL_TIME, periodKey, periodText, type PeriodSelection } from '../shared/analytics-period';
import { formatDate, formatLocalDate, formatNumber, message, type MessageKey } from '../shared/locale';
import { ComparisonStrip, PeriodSelector } from '../shared/period-controls';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { mentorApi } from './mentor-api';
import { PipelineFunnelChart, WeeklyVelocityChart } from './pipeline-charts';
import { RubricAnalyticsSection } from './rubric-analytics-section';
import './mentor.scss';

type RiskFilter = 'ALL' | 'AT_RISK' | MentorRiskReason;

const riskReasons: MentorRiskReason[] = ['PROBLEM_FLAG', 'OVERDUE_PROJECT', 'DEADLINE_AT_RISK', 'INACTIVE_TEAM', 'BOTTLENECK_REVIEW'];

const analyticsCopy = {
  kk: {
    title: 'Жетекші аналитикасы',
    subtitle: 'Тәуекел радары, жоба ағыны және апталық қарқын',
    totalProjects: 'Барлық жобалар',
    activeProjects: 'Белсенді жобалар',
    atRiskProjects: 'Тәуекелдегі жобалар',
    overdueProjects: 'Мерзімі өткен',
    inactiveTeams: 'Белсенді емес командалар',
    reviewBottlenecks: 'Тексеру кідірісі',
    problemProjects: 'Мәселелі жобалар',
    riskRadar: 'Тәуекел радары',
    filterLabel: 'Тәуекел сүзгісі',
    filterAll: 'Барлығы',
    filterAtRisk: 'Кез келген тәуекел',
    project: 'Жоба',
    team: 'Команда',
    status: 'Күйі',
    progress: 'Прогресс',
    deadline: 'Мерзімі',
    lastActivity: 'Соңғы белсенділік',
    issues: 'Сигналдар мен кідірістер',
    noActivity: 'Белсенділік жоқ',
    daysAgo: '{days} күн бұрын',
    overdueTasks: 'Мерзімі өткен тапсырма: {count}',
    uncheckedMilestones: 'Тексерілмеген кезең: {count}',
    noRisks: 'Белсенді тәуекел сигналы жоқ',
    emptyFilter: 'Таңдалған сүзгі бойынша жоба табылмады.',
    weeksLabel: 'Кезең',
    weeks8: '8 апта',
    weeks12: '12 апта',
  },
  ru: {
    title: 'Аналитика наставника',
    subtitle: 'Радар рисков, воронка проектов и недельный темп команд',
    totalProjects: 'Всего проектов',
    activeProjects: 'Активные проекты',
    atRiskProjects: 'Проекты в риске',
    overdueProjects: 'Просроченные',
    inactiveTeams: 'Неактивные команды',
    reviewBottlenecks: 'Задержки проверки',
    problemProjects: 'Проблемные проекты',
    riskRadar: 'Радар рисков',
    filterLabel: 'Фильтр рисков',
    filterAll: 'Все',
    filterAtRisk: 'С любым риском',
    project: 'Проект',
    team: 'Команда',
    status: 'Статус',
    progress: 'Прогресс',
    deadline: 'Дедлайн',
    lastActivity: 'Последняя активность',
    issues: 'Сигналы и задержки',
    noActivity: 'Нет активности',
    daysAgo: '{days} дн. назад',
    overdueTasks: 'Просроченных задач: {count}',
    uncheckedMilestones: 'Непроверенных этапов: {count}',
    noRisks: 'Рисков не выявлено',
    emptyFilter: 'По выбранному фильтру проектов не найдено.',
    weeksLabel: 'Период',
    weeks8: '8 недель',
    weeks12: '12 недель',
  },
  en: {
    title: 'Mentor analytics',
    subtitle: 'Risk radar, project pipeline funnel, and weekly team velocity',
    totalProjects: 'Total projects',
    activeProjects: 'Active projects',
    atRiskProjects: 'At-risk projects',
    overdueProjects: 'Overdue projects',
    inactiveTeams: 'Inactive teams',
    reviewBottlenecks: 'Review bottlenecks',
    problemProjects: 'Problem projects',
    riskRadar: 'Risk radar',
    filterLabel: 'Risk filter',
    filterAll: 'All',
    filterAtRisk: 'Any risk',
    project: 'Project',
    team: 'Team',
    status: 'Status',
    progress: 'Progress',
    deadline: 'Deadline',
    lastActivity: 'Last activity',
    issues: 'Signals & delays',
    noActivity: 'No activity',
    daysAgo: '{days}d ago',
    overdueTasks: 'Overdue tasks: {count}',
    uncheckedMilestones: 'Unchecked milestones: {count}',
    noRisks: 'On track',
    emptyFilter: 'No projects match the selected risk filter.',
    weeksLabel: 'Window',
    weeks8: '8 weeks',
    weeks12: '12 weeks',
  },
} as const;

/** The period argument is passed only when a period is chosen, so all-time calls stay exactly as before. */
// Trailing defaults are dropped so a mentor's all-time request keeps the original (signal-only) call shape.
const apiArgs = (selection: PeriodSelection, subjectId: number | undefined): [selection?: PeriodSelection, mentorId?: number] => {
  if (subjectId !== undefined) return [selection, subjectId];
  return selection.preset === 'ALL' ? [] : [selection];
};

export const MentorAnalyticsPage = () => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const { mentorId: rawMentorId } = useParams();
  const subjectId = role === 'HEAD' && /^\d+$/.test(rawMentorId ?? '') ? Number(rawMentorId) : undefined;
  const mayView = role === 'MENTOR' || (role === 'HEAD' && subjectId !== undefined && subjectId > 0);
  const session = useTeamSession(accountId, -310);
  const rubricSession = useTeamSession(accountId, -311);
  const sessionRef = useRef(session);
  const rubricSessionRef = useRef(rubricSession);
  sessionRef.current = session;
  rubricSessionRef.current = rubricSession;

  const [weeks, setWeeks] = useState<8 | 12>(8);
  const [selection, setSelection] = useState<PeriodSelection>(ALL_TIME);
  const [analyticsExportBusy, setAnalyticsExportBusy] = useState(false);
  const [riskFilter, setRiskFilter] = useState<RiskFilter>('ALL');
  const [overview, setOverview] = useState<MentorAnalyticsOverviewDTO>();
  const [velocity, setVelocity] = useState<MentorPipelineAnalyticsDTO>();
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [retry, setRetry] = useState(0);
  const [selectedCategoryId, setSelectedCategoryId] = useState<number>();
  const [categories, setCategories] = useState<CategoryDTO[]>([]);
  const [rubricAnalytics, setRubricAnalytics] = useState<MentorRubricAnalyticsDTO>();
  const [rubricLoading, setRubricLoading] = useState(false);
  const [rubricError, setRubricError] = useState(false);
  const [exportBusy, setExportBusy] = useState(false);
  const [exportError, setExportError] = useState(false);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const rubricAbortRef = useRef<AbortController | undefined>(undefined);
  const requestKey = `${accountId}:${role}:${subjectId}:${weeks}:${retry}:${periodKey(selection)}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';
  const t = analyticsCopy[locale];

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    if (!mayView || !accountId) {
      setOverview(undefined);
      setVelocity(undefined);
      setLoadedKey(requestKey);
      setState('denied');
      return;
    }
    try {
      const [nextOverview, nextVelocity] = await Promise.all([
        mentorApi.analyticsOverview(controller.signal, ...apiArgs(selection, subjectId)),
        mentorApi.analyticsVelocity(weeks, controller.signal, ...apiArgs(selection, subjectId)),
      ]);
      if (!current() || controller.signal.aborted) return;
      setOverview(nextOverview);
      setVelocity(nextVelocity);
      setLoadedKey(requestKey);
      setState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setOverview(undefined);
      setVelocity(undefined);
      setLoadedKey(requestKey);
      setState(requestState(error));
    }
  }, [accountId, role, subjectId, mayView, weeks, requestKey, selection]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  useEffect(() => {
    rubricAbortRef.current?.abort();
    if (!mayView || !accountId) {
      setRubricAnalytics(undefined);
      setCategories([]);
      return;
    }
    const controller = new AbortController();
    rubricAbortRef.current = controller;
    const current = rubricSessionRef.current.capture();
    setRubricLoading(true);
    setRubricError(false);
    void Promise.allSettled([
      mentorApi.analyticsEvaluations(selectedCategoryId, controller.signal, ...apiArgs(selection, subjectId)),
      mentorApi.categories(controller.signal),
    ]).then(([evalResult, catResult]) => {
      if (!current() || controller.signal.aborted) return;
      if (catResult.status === 'fulfilled') setCategories(catResult.value);
      if (evalResult.status === 'fulfilled') {
        setRubricAnalytics(evalResult.value);
        setRubricError(false);
      } else {
        setRubricAnalytics(undefined);
        setRubricError(true);
      }
      setRubricLoading(false);
    });
    return () => controller.abort();
  }, [accountId, role, subjectId, mayView, selectedCategoryId, retry, selection]);

  const handleExportCsv = async () => {
    if (exportBusy) return;
    setExportBusy(true);
    setExportError(false);
    try {
      await mentorApi.exportGradesCsv(locale);
    } catch {
      setExportError(true);
    } finally {
      setExportBusy(false);
    }
  };

  const handleExportAnalyticsCsv = async () => {
    if (analyticsExportBusy) return;
    setAnalyticsExportBusy(true);
    setExportError(false);
    try {
      await (subjectId === undefined
        ? mentorApi.exportAnalyticsCsv(selection, locale)
        : mentorApi.exportAnalyticsCsv(selection, locale, subjectId));
    } catch {
      setExportError(true);
    } finally {
      setAnalyticsExportBusy(false);
    }
  };

  const comparison = useMemo(() => {
    const parts = [overview?.comparison, velocity?.comparison, rubricAnalytics?.comparison].filter(part => part !== undefined);
    return parts.length === 0 ? undefined : { previousPeriod: parts[0].previousPeriod, metrics: parts.flatMap(part => part.metrics) };
  }, [overview, velocity, rubricAnalytics]);

  const filteredProjects = useMemo(() => {
    const items = overview?.projects ?? [];
    if (riskFilter === 'ALL') return items;
    if (riskFilter === 'AT_RISK') return items.filter(item => item.riskReasons.length > 0);
    return items.filter(item => item.riskReasons.includes(riskFilter));
  }, [overview, riskFilter]);

  return (
    <section className="cf-page cf-mentor cf-mentor-analytics" aria-labelledby="cf-mentor-analytics-heading">
      <header className="cf-mentor-head">
        <div>
          <h1 id="cf-mentor-analytics-heading">
            <CfIcon name="chart" size={28} />
            {t.title}
          </h1>
          <p className="cf-mentor-subtitle">{t.subtitle}</p>
        </div>
        <div className="cf-analytics-head-actions">
          <div className="cf-analytics-weeks">
            <label htmlFor="cf-analytics-weeks-select">{t.weeksLabel}</label>
            <select
              id="cf-analytics-weeks-select"
              value={weeks}
              disabled={selection.preset !== 'ALL'}
              onChange={event => setWeeks(Number(event.target.value) === 12 ? 12 : 8)}
            >
              <option value={8}>{t.weeks8}</option>
              <option value={12}>{t.weeks12}</option>
            </select>
          </div>
          <PeriodSelector locale={locale} value={selection} onApply={setSelection} />
          {role === 'MENTOR' && (
            <button type="button" className="cf-analytics-export-btn" disabled={exportBusy} onClick={() => void handleExportCsv()}>
              {exportBusy ? message(locale, 'exportGradesLoading') : message(locale, 'exportGradesCsv')}
            </button>
          )}
          {mayView && (
            <button
              type="button"
              className="cf-analytics-export-btn"
              disabled={analyticsExportBusy}
              onClick={() => void handleExportAnalyticsCsv()}
            >
              {analyticsExportBusy ? periodText(locale).exporting : periodText(locale).analyticsCsv}
            </button>
          )}
        </div>
      </header>

      {exportError && (
        <p className="cf-analytics-export-error" role="alert">
          {message(locale, 'exportGradesError')}
        </p>
      )}

      <RequestState state={visibleState} retry={() => setRetry(value => value + 1)} />

      {visibleState === 'ready' && overview && velocity && (
        <>
          <ComparisonStrip locale={locale} comparison={comparison} />
          <div className="cf-analytics-kpis">
            <div className="cf-analytics-kpi">
              <span>{t.totalProjects}</span>
              <strong>{formatNumber(overview.totalProjects, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi">
              <span>{t.activeProjects}</span>
              <strong>{formatNumber(overview.activeProjects, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi cf-analytics-kpi-warn">
              <span>{t.atRiskProjects}</span>
              <strong>{formatNumber(overview.atRiskProjects, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi cf-analytics-kpi-warn">
              <span>{t.overdueProjects}</span>
              <strong>{formatNumber(overview.overdueProjects, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi">
              <span>{t.inactiveTeams}</span>
              <strong>{formatNumber(overview.inactiveTeams, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi">
              <span>{t.reviewBottlenecks}</span>
              <strong>{formatNumber(overview.reviewBottlenecks, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi">
              <span>{t.problemProjects}</span>
              <strong>{formatNumber(overview.problemProjects, locale)}</strong>
            </div>
          </div>

          <section className="cf-analytics-card" aria-labelledby="cf-risk-radar-heading">
            <header className="cf-analytics-card-head">
              <h2 id="cf-risk-radar-heading">{t.riskRadar}</h2>
              <div className="cf-analytics-filters" role="group" aria-label={t.filterLabel}>
                <button type="button" aria-pressed={riskFilter === 'ALL'} onClick={() => setRiskFilter('ALL')}>
                  {t.filterAll}
                </button>
                <button type="button" aria-pressed={riskFilter === 'AT_RISK'} onClick={() => setRiskFilter('AT_RISK')}>
                  {t.filterAtRisk}
                </button>
                {riskReasons.map(reason => (
                  <button key={reason} type="button" aria-pressed={riskFilter === reason} onClick={() => setRiskFilter(reason)}>
                    {message(locale, `mentorRisk${reason}` as MessageKey)}
                  </button>
                ))}
              </div>
            </header>

            {filteredProjects.length === 0 ? (
              <p className="cf-analytics-empty">{t.emptyFilter}</p>
            ) : (
              <div className="cf-analytics-table-wrap">
                <table className="cf-analytics-table">
                  <thead>
                    <tr>
                      <th scope="col">{t.project}</th>
                      <th scope="col">{t.team}</th>
                      <th scope="col">{t.status}</th>
                      <th scope="col">{t.progress}</th>
                      <th scope="col">{t.deadline}</th>
                      <th scope="col">{t.lastActivity}</th>
                      <th scope="col">{t.issues}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredProjects.map((item: MentorProjectHealthDTO) => (
                      <tr key={item.projectId}>
                        <td>
                          <Link to={`/projects/${item.projectId}/overview`}>{item.title}</Link>
                        </td>
                        <td>{item.teamName}</td>
                        <td>{message(locale, `projectStatus${item.status}` as MessageKey)}</td>
                        <td>{`${formatNumber(item.progressPercent, locale)}%`}</td>
                        <td>
                          <time dateTime={item.deadline}>{formatLocalDate(item.deadline, locale)}</time>
                        </td>
                        <td>
                          {item.lastActivityAt ? (
                            <span>
                              {formatDate(item.lastActivityAt, locale)}
                              {item.daysSinceActivity !== undefined && (
                                <small className="cf-analytics-muted">
                                  {' '}
                                  ({t.daysAgo.replace('{days}', String(item.daysSinceActivity))})
                                </small>
                              )}
                            </span>
                          ) : (
                            <span className="cf-analytics-muted">{t.noActivity}</span>
                          )}
                        </td>
                        <td>
                          <div className="cf-analytics-badges">
                            {item.riskReasons.length > 0 ? (
                              item.riskReasons.map(reason => (
                                <span key={reason} className={`cf-risk-badge cf-risk-${reason.toLowerCase()}`}>
                                  {message(locale, `mentorRisk${reason}` as MessageKey)}
                                </span>
                              ))
                            ) : (
                              <span className="cf-risk-badge cf-risk-ok">{t.noRisks}</span>
                            )}
                            {item.overdueTaskCount > 0 && (
                              <span className="cf-analytics-muted">{t.overdueTasks.replace('{count}', String(item.overdueTaskCount))}</span>
                            )}
                            {item.uncheckedMilestoneCount > 0 && (
                              <span className="cf-analytics-muted">
                                {t.uncheckedMilestones.replace('{count}', String(item.uncheckedMilestoneCount))}
                              </span>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <div className="cf-analytics-charts-grid">
            <PipelineFunnelChart analytics={velocity} locale={locale} />
            <WeeklyVelocityChart points={velocity.weeklyVelocity} locale={locale} />
          </div>

          <RubricAnalyticsSection
            analytics={rubricAnalytics}
            categories={categories}
            selectedCategoryId={selectedCategoryId}
            onCategoryChange={setSelectedCategoryId}
            loading={rubricLoading}
            error={rubricError}
            locale={locale}
          />
        </>
      )}
    </section>
  );
};
