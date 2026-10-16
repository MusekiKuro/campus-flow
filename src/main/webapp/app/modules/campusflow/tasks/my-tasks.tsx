import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, PageProjectSummaryDTO, PageTaskDTO, ProjectSummaryDTO, TaskDTO } from 'app/shared/api/campusflow';
import {
  getAuthSessionEpoch,
  getAuthSessionIdentity,
  isAuthSessionIdentityCurrent,
  type AuthSessionIdentity,
} from 'app/shared/reducers/auth-session';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatLocalDate, formatNumber, message, type MessageKey } from '../shared/locale';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from '../projects/project-api';
import { RequestState } from '../shell/request-state';
import type { MyTaskFilters } from './task-api';
import { taskApi } from './task-api';
import './tasks.scss';

type QueueKind = 'mine' | 'leader';
type DateFilter = 'deadlineFrom' | 'deadlineTo';
const pageSizes = [10, 20, 50, 100];
const sortOptions = ['deadline,asc', 'deadline,desc', 'priority,desc', 'updatedAt,desc'] as const;
const sortLabels: Record<(typeof sortOptions)[number], MessageKey> = {
  'deadline,asc': 'taskSortDeadlineAsc',
  'deadline,desc': 'taskSortDeadlineDesc',
  'priority,desc': 'taskSortPriorityDesc',
  'updatedAt,desc': 'taskSortUpdatedDesc',
};
const taskStatuses = ['TODO', 'IN_PROGRESS', 'REVIEW', 'DONE'] as const;
const isTaskStatus = (value: string | null): value is NonNullable<MyTaskFilters['status']> =>
  value !== null && taskStatuses.includes(value as (typeof taskStatuses)[number]);

const positiveInteger = (value: string): number | undefined => {
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : undefined;
};

const loadProjectDirectory = async (signal: AbortSignal): Promise<ProjectSummaryDTO[]> => {
  const first: PageProjectSummaryDTO = await projectApi.list(0, {}, signal);
  const nextPages = Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, index) => index + 1);
  const remaining = await Promise.all(nextPages.map(page => projectApi.list(page, {}, signal)));
  return [first, ...remaining].flatMap(page => page.content);
};

const withProjectMetadata = async (page: PageTaskDTO, projects: ProjectSummaryDTO[], signal: AbortSignal): Promise<ProjectSummaryDTO[]> => {
  const known = new Set(projects.map(project => project.id));
  const missing = [...new Set(page.content.map(task => task.projectId).filter(id => !known.has(id)))];
  const fetched = await Promise.all(missing.map(id => projectApi.summary(id, signal)));
  return [...projects, ...fetched];
};

const useTaskPage = (
  kind: QueueKind,
  filters: MyTaskFilters,
  pageNumber: number,
  pageSize: number,
  sort: string,
  onPageClamp: (page: number) => void,
) => {
  const account = useAppSelector(state => state.authentication.account);
  const accountId = account.id;
  const role = account.role;
  const sessionEpoch = getAuthSessionEpoch();
  const session = useTeamSession(accountId, kind === 'mine' ? 1 : 2);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const filtersKey = JSON.stringify(filters);
  const requestKey = `${accountId ?? ''}:${role ?? ''}:${sessionEpoch}:${kind}:${pageNumber}:${pageSize}:${sort}:${filtersKey}`;
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [page, setPage] = useState<PageTaskDTO>();
  const [projects, setProjects] = useState<ProjectSummaryDTO[]>([]);
  const [projectsOwner, setProjectsOwner] = useState<{ accountId?: number; role?: string; identity: AuthSessionIdentity }>();
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const current = sessionRef.current.capture();
    const sessionIdentity = getAuthSessionIdentity();
    setState('loading');
    const load = async () => {
      if (role !== 'STUDENT') {
        setPage(undefined);
        setProjects([]);
        setProjectsOwner(undefined);
        setLoadedKey(requestKey);
        setState('denied');
        return;
      }
      try {
        const queryFilters = JSON.parse(filtersKey) as MyTaskFilters;
        const [result, directory] = await Promise.all([
          kind === 'mine'
            ? taskApi.myTasks(pageNumber, queryFilters, pageSize, sort, controller.signal)
            : taskApi.leaderReviews(pageNumber, pageSize, sort, controller.signal),
          loadProjectDirectory(controller.signal),
        ]);
        const completeDirectory = await withProjectMetadata(result, directory, controller.signal);
        if (!current() || controller.signal.aborted) return;
        if (result.content.length === 0 && result.totalElements > 0) {
          if (result.totalPages > 0 && pageNumber >= result.totalPages) {
            setPage(undefined);
            setLoadedKey('');
            setState('loading');
            onPageClamp(Math.max(0, result.totalPages - 1));
            return;
          }
          setPage(undefined);
          setLoadedKey(requestKey);
          setState('error');
          return;
        }
        setPage(result);
        setProjects(completeDirectory);
        setProjectsOwner({ accountId, role, identity: sessionIdentity });
        setLoadedKey(requestKey);
        setState(result.content.length === 0 ? 'empty' : 'ready');
      } catch (error) {
        if (!current() || controller.signal.aborted) return;
        const nextState = requestState(error);
        if (nextState === 'denied' || nextState === 'expired') {
          setProjects([]);
          setProjectsOwner(undefined);
        }
        setPage(undefined);
        setLoadedKey(requestKey);
        setState(nextState);
      }
    };
    void load();
    return () => controller.abort();
  }, [accountId, role, sessionEpoch, kind, pageNumber, pageSize, sort, filtersKey, retry, requestKey, onPageClamp]);

  return {
    state: loadedKey === requestKey ? state : 'loading',
    page: loadedKey === requestKey ? page : undefined,
    projects:
      role === 'STUDENT' &&
      projectsOwner &&
      projectsOwner.accountId === accountId &&
      projectsOwner.role === role &&
      isAuthSessionIdentityCurrent(projectsOwner.identity)
        ? projects
        : [],
    reload: () => setRetry(value => value + 1),
  };
};

const TaskRows = ({ tasks, projects }: { tasks: TaskDTO[]; projects: ProjectSummaryDTO[] }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const projectById = new Map(projects.map(project => [project.id, project]));
  return (
    <ol className="cf-my-task-list">
      {tasks.map(task => {
        const project = projectById.get(task.projectId);
        if (!project) return null;
        return (
          <li className="cf-my-task-row" key={task.id}>
            <span className="cf-my-task-number" aria-hidden="true" />
            <div className="cf-my-task-main">
              <Link to={`/projects/${task.projectId}/tasks?task=${task.id}`}>{task.title}</Link>
              <span>{`${project.title} · ${project.teamName}`}</span>
            </div>
            <span className={`cf-my-task-status cf-my-task-status-${task.status.toLowerCase()}`}>
              {message(locale, `taskStatus${task.status}` as MessageKey)}
            </span>
            <span>{message(locale, `taskPriority${task.priority}` as MessageKey)}</span>
            <time dateTime={task.deadline}>{formatLocalDate(task.deadline, locale)}</time>
          </li>
        );
      })}
    </ol>
  );
};

const Pager = ({
  page,
  pageNumber,
  pageSize,
  onPage,
  onPageSize,
}: {
  page: PageTaskDTO;
  pageNumber: number;
  pageSize: number;
  onPage: (value: number) => void;
  onPageSize: (value: number) => void;
}) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const pageCount = Math.max(1, page.totalPages);
  return (
    <nav className="cf-my-task-pager" aria-label={message(locale, 'taskPagination')}>
      <button type="button" disabled={pageNumber <= 0} onClick={() => onPage(pageNumber - 1)}>
        {message(locale, 'previous')}
      </button>
      <span>
        {message(locale, 'page')} {formatNumber(pageNumber + 1, locale)} / {formatNumber(pageCount, locale)}
      </span>
      <label>
        <span>{message(locale, 'taskPageSize')}</span>
        <select aria-label={message(locale, 'taskPageSize')} value={pageSize} onChange={event => onPageSize(Number(event.target.value))}>
          {pageSizes.map(size => (
            <option key={size} value={size}>
              {size}
            </option>
          ))}
        </select>
      </label>
      <button type="button" disabled={pageNumber + 1 >= page.totalPages} onClick={() => onPage(pageNumber + 1)}>
        {message(locale, 'next')}
      </button>
    </nav>
  );
};

const FilterForm = ({
  projects,
  filters,
  onChange,
  onSubmit,
  sort,
  onSort,
}: {
  projects: ProjectSummaryDTO[];
  filters: MyTaskFilters;
  onChange: (next: MyTaskFilters) => void;
  onSubmit: (event: React.FormEvent<HTMLFormElement>) => void;
  sort: string;
  onSort: (value: string) => void;
}) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const teams = useMemo(() => [...new Map(projects.map(project => [project.teamId, project.teamName])).entries()], [projects]);
  const changeDate = (key: DateFilter, value: string) => onChange({ ...filters, [key]: value || undefined });
  return (
    <form className="cf-my-task-filters" onSubmit={onSubmit}>
      <label>
        <span>{message(locale, 'team')}</span>
        <select
          aria-label={message(locale, 'team')}
          value={filters.teamId ?? ''}
          onChange={event => onChange({ ...filters, teamId: positiveInteger(event.target.value), projectId: undefined })}
        >
          <option value="">{message(locale, 'taskAllTeams')}</option>
          {teams.map(([id, name]) => (
            <option key={id} value={id}>
              {name}
            </option>
          ))}
        </select>
      </label>
      <label>
        <span>{message(locale, 'taskProject')}</span>
        <select
          aria-label={message(locale, 'taskProject')}
          value={filters.projectId ?? ''}
          onChange={event => onChange({ ...filters, projectId: positiveInteger(event.target.value) })}
        >
          <option value="">{message(locale, 'taskAllProjects')}</option>
          {projects
            .filter(project => filters.teamId === undefined || project.teamId === filters.teamId)
            .map(project => (
              <option key={project.id} value={project.id}>
                {project.title}
              </option>
            ))}
        </select>
      </label>
      <label>
        <span>{message(locale, 'taskStatusFilter')}</span>
        <select
          aria-label={message(locale, 'taskStatusFilter')}
          value={filters.status ?? ''}
          onChange={event => onChange({ ...filters, status: (event.target.value || undefined) as MyTaskFilters['status'] })}
        >
          <option value="">{message(locale, 'taskAllStatuses')}</option>
          {(['TODO', 'IN_PROGRESS', 'REVIEW', 'DONE'] as const).map(status => (
            <option key={status} value={status}>
              {message(locale, `taskStatus${status}` as MessageKey)}
            </option>
          ))}
        </select>
      </label>
      <label>
        <span>{message(locale, 'taskPriorityFilter')}</span>
        <select
          aria-label={message(locale, 'taskPriorityFilter')}
          value={filters.priority ?? ''}
          onChange={event => onChange({ ...filters, priority: (event.target.value || undefined) as MyTaskFilters['priority'] })}
        >
          <option value="">{message(locale, 'taskAllPriorities')}</option>
          {(['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'] as const).map(priority => (
            <option key={priority} value={priority}>
              {message(locale, `taskPriority${priority}` as MessageKey)}
            </option>
          ))}
        </select>
      </label>
      <label>
        <span>{message(locale, 'taskDeadlineFrom')}</span>
        <input type="date" value={filters.deadlineFrom ?? ''} onChange={event => changeDate('deadlineFrom', event.target.value)} />
      </label>
      <label>
        <span>{message(locale, 'taskDeadlineTo')}</span>
        <input type="date" value={filters.deadlineTo ?? ''} onChange={event => changeDate('deadlineTo', event.target.value)} />
      </label>
      <label>
        <span>{message(locale, 'taskSort')}</span>
        <select aria-label={message(locale, 'taskSort')} value={sort} onChange={event => onSort(event.target.value)}>
          {sortOptions.map(option => (
            <option key={option} value={option}>
              {message(locale, sortLabels[option])}
            </option>
          ))}
        </select>
      </label>
      <button className="cf-task-primary" type="submit">
        {message(locale, 'taskApplyFilters')}
      </button>
    </form>
  );
};

const TaskQueuePage = ({ kind, embedded = false }: { kind: QueueKind; embedded?: boolean }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [searchParams] = useSearchParams();
  const rawStatus = searchParams.get('status');
  const requestedStatus = !embedded && kind === 'mine' && isTaskStatus(rawStatus) ? rawStatus : undefined;
  const initialFilters: MyTaskFilters = requestedStatus ? { status: requestedStatus } : {};
  const [draftFilters, setDraftFilters] = useState<MyTaskFilters>(initialFilters);
  const [filters, setFilters] = useState<MyTaskFilters>(initialFilters);
  const [pageNumber, setPageNumber] = useState(0);
  const [pageSize, setPageSize] = useState(embedded ? 10 : 20);
  const [sort, setSort] = useState('deadline,asc');
  const result = useTaskPage(kind, filters, pageNumber, pageSize, sort, setPageNumber);
  const emptyMessage = kind === 'mine' ? (Object.keys(filters).length ? 'myTasksNoResults' : 'myTasksEmpty') : 'leaderQueueEmpty';
  const apply = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setFilters(
      Object.fromEntries(Object.entries(draftFilters).filter(([, value]) => value !== undefined && value !== '')) as MyTaskFilters,
    );
    setPageNumber(0);
  };
  const changePageSize = (value: number) => {
    setPageSize(Math.min(100, Math.max(1, value)));
    setPageNumber(0);
  };

  return (
    <section
      className={`cf-page cf-my-tasks${embedded ? ' cf-my-tasks-embedded' : ''}`}
      aria-labelledby={embedded ? 'cf-dashboard-my-tasks-heading' : 'cf-my-tasks-heading'}
    >
      <header className="cf-my-tasks-heading">
        {!embedded && <p className="cf-eyebrow">CampusFlow</p>}
        {embedded ? (
          <h2 id="cf-dashboard-my-tasks-heading">{message(locale, 'myTasks')}</h2>
        ) : (
          <h1 id="cf-my-tasks-heading">{message(locale, kind === 'mine' ? 'myTasks' : 'leaderTaskReviews')}</h1>
        )}
        {!embedded && kind === 'mine' && <Link to="/leader/task-reviews">{message(locale, 'leaderTaskReviews')}</Link>}
        {!embedded && kind === 'leader' && <Link to="/my-tasks">{message(locale, 'myTasks')}</Link>}
      </header>
      {kind === 'mine' && (
        <FilterForm
          projects={result.projects}
          filters={draftFilters}
          onChange={setDraftFilters}
          onSubmit={apply}
          sort={sort}
          onSort={setSort}
        />
      )}
      {result.state === 'ready' && result.page && (
        <p className="cf-my-task-total">
          {message(locale, 'taskResults').replace('{count}', formatNumber(result.page.totalElements, locale))}
        </p>
      )}
      {result.state === 'empty' ? (
        <RequestState state="empty" emptyMessage={emptyMessage} />
      ) : result.state !== 'ready' ? (
        <RequestState state={result.state} retry={result.reload} />
      ) : result.page ? (
        <>
          <TaskRows tasks={result.page.content} projects={result.projects} />
          <Pager page={result.page} pageNumber={pageNumber} pageSize={pageSize} onPage={setPageNumber} onPageSize={changePageSize} />
        </>
      ) : null}
      {embedded && (
        <Link className="cf-my-tasks-all-link" to="/my-tasks">
          {message(locale, 'myTasks')}
        </Link>
      )}
    </section>
  );
};

export const MyTasks = () => <TaskQueuePage kind="mine" />;
export const EmbeddedMyTasks = () => <TaskQueuePage kind="mine" embedded />;
export const LeaderTaskReviews = () => <TaskQueuePage kind="leader" />;
