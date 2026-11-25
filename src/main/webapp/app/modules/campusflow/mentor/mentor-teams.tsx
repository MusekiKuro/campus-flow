import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, MentorAnalyticsOverviewDTO, MentorProjectHealthDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatLocalDate, formatNumber, message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { mentorApi } from './mentor-api';
import './mentor.scss';

const teamsCopy = {
  kk: {
    title: 'Жетекшілік ететін командалар',
    subtitle: 'Бекітілген командалар және олардың жобалары',
    team: 'Команда',
    projects: 'Жобалар',
    status: 'Күйі',
    progress: 'Прогресс',
    deadline: 'Мерзімі',
    risks: 'Тәуекелдер',
    noTeams: 'Жетекшілік ететін командалар әлі жоқ.',
    projectCount: '{count} жоба',
    atRiskCount: 'Тәуекелде: {count}',
  },
  ru: {
    title: 'Курируемые команды',
    subtitle: 'Закреплённые команды и состояние их проектов',
    team: 'Команда',
    projects: 'Проекты',
    status: 'Статус',
    progress: 'Прогресс',
    deadline: 'Дедлайн',
    risks: 'Риски',
    noTeams: 'У вас пока нет курируемых команд.',
    projectCount: 'Проектов: {count}',
    atRiskCount: 'В риске: {count}',
  },
  en: {
    title: 'Supervised teams',
    subtitle: 'Assigned teams and their current project health',
    team: 'Team',
    projects: 'Projects',
    status: 'Status',
    progress: 'Progress',
    deadline: 'Deadline',
    risks: 'Risks',
    noTeams: 'No supervised teams yet.',
    projectCount: '{count} projects',
    atRiskCount: 'At risk: {count}',
  },
} as const;

type TeamGroup = {
  teamId: number;
  teamName: string;
  projects: MentorProjectHealthDTO[];
  atRiskCount: number;
};

export const MentorTeamsPage = () => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, -320);
  const sessionRef = useRef(session);
  sessionRef.current = session;

  const [overview, setOverview] = useState<MentorAnalyticsOverviewDTO>();
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [retry, setRetry] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const requestKey = `${accountId}:${role}:${retry}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';
  const t = teamsCopy[locale];

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    if (role !== 'MENTOR' || !accountId) {
      setOverview(undefined);
      setLoadedKey(requestKey);
      setState('denied');
      return;
    }
    try {
      const next = await mentorApi.analyticsOverview(controller.signal);
      if (!current() || controller.signal.aborted) return;
      setOverview(next);
      setLoadedKey(requestKey);
      setState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setOverview(undefined);
      setLoadedKey(requestKey);
      setState(requestState(error));
    }
  }, [accountId, role, requestKey]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  const teams = useMemo<TeamGroup[]>(() => {
    const grouped = new Map<number, TeamGroup>();
    for (const project of overview?.projects ?? []) {
      const existing = grouped.get(project.teamId);
      if (existing) {
        existing.projects.push(project);
        if (project.riskReasons.length > 0) existing.atRiskCount += 1;
      } else {
        grouped.set(project.teamId, {
          teamId: project.teamId,
          teamName: project.teamName,
          projects: [project],
          atRiskCount: project.riskReasons.length > 0 ? 1 : 0,
        });
      }
    }
    return [...grouped.values()].sort((a, b) => a.teamName.localeCompare(b.teamName));
  }, [overview]);

  return (
    <section className="cf-page cf-mentor cf-mentor-teams" aria-labelledby="cf-mentor-teams-heading">
      <header className="cf-mentor-head">
        <div>
          <h1 id="cf-mentor-teams-heading">
            <CfIcon name="users" size={28} />
            {t.title}
          </h1>
          <p className="cf-mentor-subtitle">{t.subtitle}</p>
        </div>
        <nav className="cf-mentor-queues" aria-label={message(locale, 'navigation')}>
          <Link to="/mentor/projects">{message(locale, 'assignedProjects')}</Link>
          <Link to="/mentor/analytics">{message(locale, 'mentorAnalytics')}</Link>
        </nav>
      </header>

      <RequestState state={visibleState} retry={() => setRetry(value => value + 1)} />

      {visibleState === 'ready' &&
        (teams.length === 0 ? (
          <p className="cf-analytics-empty">{t.noTeams}</p>
        ) : (
          <div className="cf-analytics-table-wrap">
            <table className="cf-analytics-table">
              <thead>
                <tr>
                  <th scope="col">{t.team}</th>
                  <th scope="col">{t.projects}</th>
                  <th scope="col">{t.status}</th>
                  <th scope="col">{t.progress}</th>
                  <th scope="col">{t.deadline}</th>
                  <th scope="col">{t.risks}</th>
                </tr>
              </thead>
              <tbody>
                {teams.flatMap(team =>
                  team.projects.map((project, index) => (
                    <tr key={project.projectId}>
                      {index === 0 && (
                        <th scope="rowgroup" rowSpan={team.projects.length} className="cf-team-group-cell">
                          <div>{team.teamName}</div>
                          <small className="cf-analytics-muted">
                            {t.projectCount.replace('{count}', String(team.projects.length))}
                            {team.atRiskCount > 0 ? ` · ${t.atRiskCount.replace('{count}', String(team.atRiskCount))}` : ''}
                          </small>
                        </th>
                      )}
                      <td>
                        <Link to={`/projects/${project.projectId}/overview`}>{project.title}</Link>
                      </td>
                      <td>{message(locale, `projectStatus${project.status}` as MessageKey)}</td>
                      <td>{`${formatNumber(project.progressPercent, locale)}%`}</td>
                      <td>
                        <time dateTime={project.deadline}>{formatLocalDate(project.deadline, locale)}</time>
                      </td>
                      <td>
                        <div className="cf-analytics-badges">
                          {project.riskReasons.map(reason => (
                            <span key={reason} className={`cf-risk-badge cf-risk-${reason.toLowerCase()}`}>
                              {message(locale, `mentorRisk${reason}` as MessageKey)}
                            </span>
                          ))}
                        </div>
                      </td>
                    </tr>
                  )),
                )}
              </tbody>
            </table>
          </div>
        ))}
    </section>
  );
};
