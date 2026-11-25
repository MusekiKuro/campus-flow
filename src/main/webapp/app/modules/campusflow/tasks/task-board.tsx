import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, PageTaskDTO, ProjectDTO, TaskDTO, TaskPriority, TaskStatus, UserSummaryDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { taskText } from './task-copy';
import { TaskDetail } from './task-detail';
import { blankTaskForm, taskFieldErrors, validateTaskForm, TaskFormFields, type TaskFormErrors, type TaskFormValues } from './task-form';
import { taskApi, type TaskFilters } from './task-api';
import { formatLocalDate } from '../shared/locale';
import './tasks.scss';

const statuses: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'REVIEW', 'DONE'];
const priorities: TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
const sortOptions = ['deadline,asc', 'title,asc', 'priority,asc', 'status,asc'] as const;
type SortOption = (typeof sortOptions)[number];
type View = 'list' | 'board';

const blankPage = (page = 0): PageTaskDTO => ({ content: [], page, size: 20, totalElements: 0, totalPages: 0 });
const blankLanes = (): Record<TaskStatus, PageTaskDTO> => ({
  TODO: blankPage(),
  IN_PROGRESS: blankPage(),
  REVIEW: blankPage(),
  DONE: blankPage(),
});
const defaultView = (): View =>
  typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia('(max-width: 767px)').matches
    ? 'list'
    : 'board';

const taskName = (person: UserSummaryDTO): string => `${person.firstName} ${person.lastName}`.trim();

const taskQueryInfo = (searchParams: URLSearchParams, ownerKey: string) => {
  const values = searchParams.getAll('task');
  const raw = values.length === 1 ? values[0] : undefined;
  const parsed = raw && /^[1-9]\d*$/.test(raw) ? Number(raw) : undefined;
  return {
    count: values.length,
    key: `${ownerKey}:${values.join('\u0000')}`,
    taskId: parsed !== undefined && Number.isSafeInteger(parsed) ? parsed : undefined,
  };
};

type TeamSessionReference = { current: ReturnType<typeof useTeamSession> };

const useTaskQuery = ({
  accountId,
  projectId,
  queryKey,
  queryCount,
  taskId,
  retry,
  sessionRef,
}: {
  accountId?: number;
  projectId: number;
  queryKey: string;
  queryCount: number;
  taskId?: number;
  retry: number;
  sessionRef: TeamSessionReference;
}) => {
  const abortRef = useRef<AbortController | undefined>(undefined);
  const sequenceRef = useRef(0);
  const [selectedTask, setSelectedTask] = useState<TaskDTO>();
  const [selectedTaskKey, setSelectedTaskKey] = useState('');
  const [read, setRead] = useState<{ key: string; state: State }>({ key: '', state: 'loading' });

  useEffect(() => {
    abortRef.current?.abort();
    const sequence = ++sequenceRef.current;
    setSelectedTask(undefined);
    setSelectedTaskKey('');

    if (queryCount === 0) {
      setRead({ key: queryKey, state: 'ready' });
      return;
    }
    if (queryCount !== 1 || taskId === undefined) {
      setRead({ key: queryKey, state: 'denied' });
      return;
    }

    const controller = new AbortController();
    abortRef.current = controller;
    setRead({ key: queryKey, state: 'loading' });
    const current = sessionRef.current.current();
    void taskApi
      .get(taskId, controller.signal)
      .then(task => {
        if (controller.signal.aborted || sequence !== sequenceRef.current || !current()) return;
        if (task.id !== taskId || task.projectId !== projectId) {
          setRead({ key: queryKey, state: 'denied' });
          return;
        }
        setSelectedTask(task);
        setSelectedTaskKey(queryKey);
        setRead({ key: queryKey, state: 'ready' });
      })
      .catch(error => {
        if (controller.signal.aborted || sequence !== sequenceRef.current || !current()) return;
        setRead({ key: queryKey, state: requestState(error) });
      });

    return () => controller.abort();
  }, [accountId, projectId, queryKey, queryCount, taskId, retry, sessionRef]);

  return {
    selectedTask: queryCount > 0 && selectedTaskKey === queryKey ? selectedTask : undefined,
    state: queryCount === 0 ? undefined : read.key === queryKey ? read.state : 'loading',
  };
};

const TaskQueryGate = ({
  hasQuery,
  task,
  project,
  canWrite,
  canWriteAttachments,
  isLeader,
  participants,
  locale,
  state,
  retry,
  onClose,
  onChanged,
  children,
}: {
  hasQuery: boolean;
  task?: TaskDTO;
  project: ProjectDTO;
  canWrite: boolean;
  canWriteAttachments: boolean;
  isLeader: boolean;
  participants: UserSummaryDTO[];
  locale: Locale;
  state?: State;
  retry: () => void;
  onClose: () => void;
  onChanged: () => void;
  children: React.ReactNode;
}) => {
  if (task)
    return (
      <TaskDetail
        key={`${project.id}:${task.id}`}
        project={project}
        task={task}
        canWrite={canWrite}
        canWriteAttachments={canWriteAttachments}
        isLeader={isLeader}
        participants={participants}
        onClose={onClose}
        onChanged={onChanged}
      />
    );
  if (hasQuery)
    return (
      <section className="cf-task-board" aria-labelledby="cf-task-heading">
        <header className="cf-task-board-head">
          <div>
            <p className="cf-task-identity">{project.title}</p>
            <h2 id="cf-task-heading">{taskText(locale, 'tasks')}</h2>
          </div>
        </header>
        <RequestState state={state || 'loading'} retry={retry} />
        <button type="button" className="cf-task-secondary" onClick={onClose}>
          {taskText(locale, 'closeDetails')}
        </button>
      </section>
    );
  return <>{children}</>;
};

export const TaskBoard = ({
  project,
  canWrite,
  canWriteAttachments = false,
  isLeader,
  participants,
  onChanged,
}: {
  project: ProjectDTO;
  canWrite: boolean;
  canWriteAttachments?: boolean;
  isLeader: boolean;
  participants: UserSummaryDTO[];
  onChanged: () => void;
}) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const abortRef = useRef<AbortController | undefined>(undefined);
  const [searchParams, setSearchParams] = useSearchParams();
  const [view, setView] = useState<View>(defaultView);
  const [filters, setFilters] = useState<TaskFilters>({});
  const [sort, setSort] = useState<SortOption>('deadline,asc');
  const [page, setPage] = useState(0);
  const [mobileLane, setMobileLane] = useState<TaskStatus>('TODO');
  const [lanePages, setLanePages] = useState<Record<TaskStatus, number>>({ TODO: 0, IN_PROGRESS: 0, REVIEW: 0, DONE: 0 });
  const [pageData, setPageData] = useState<PageTaskDTO>(blankPage());
  const [lanes, setLanes] = useState<Record<TaskStatus, PageTaskDTO>>(blankLanes());
  const [loadState, setLoadState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [deepLinkRetry, setDeepLinkRetry] = useState(0);
  const [createOpen, setCreateOpen] = useState(false);
  const [createValues, setCreateValues] = useState<TaskFormValues>(blankTaskForm);
  const [createErrors, setCreateErrors] = useState<TaskFormErrors>({});
  const [createState, setCreateState] = useState<State>('ready');
  const [createUnknown, setCreateUnknown] = useState(false);
  const [createCheckPending, setCreateCheckPending] = useState(false);
  const [createListChecked, setCreateListChecked] = useState(false);
  const [createOwner, setCreateOwner] = useState(accountId);
  const createBusyRef = useRef(false);

  const activeStatuses = filters.status ? [filters.status] : statuses;
  const loadKey = `${accountId}:${project.id}:${view}:${page}:${JSON.stringify(filters)}:${sort}:${JSON.stringify(lanePages)}`;
  const visibleState: State = loadedKey === loadKey ? loadState : 'loading';
  const visiblePage = loadedKey === loadKey ? pageData : blankPage(page);
  const visibleLanes = loadedKey === loadKey ? lanes : blankLanes();
  const canCreate = canWrite && ['DRAFT', 'APPROVED', 'IN_PROGRESS'].includes(project.status);
  const hasFilters = Boolean(filters.status || filters.priority || filters.assigneeId);
  const createForm = createOwner === accountId ? createValues : blankTaskForm();
  const canPageList = visiblePage.totalPages > 1;
  const ownerKey = useMemo(() => `${accountId}:${project.id}`, [accountId, project.id]);
  const queryInfo = taskQueryInfo(searchParams, ownerKey);
  const hasTaskQuery = queryInfo.count > 0;
  const taskQuery = useTaskQuery({
    accountId,
    projectId: project.id,
    queryKey: queryInfo.key,
    queryCount: queryInfo.count,
    taskId: queryInfo.taskId,
    retry: deepLinkRetry,
    sessionRef,
  });

  const load = useCallback(async () => {
    const current = sessionRef.current.capture();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setLoadState('loading');
    try {
      if (view === 'list') {
        const result = await taskApi.list(project.id, page, filters, controller.signal, sort);
        if (!current() || controller.signal.aborted) return;
        const lastPage = Math.max(0, result.totalPages - 1);
        if (page > lastPage) {
          setPage(lastPage);
          return;
        }
        setPageData(result);
        setLoadedKey(loadKey);
        setLoadState('ready');
        if (createUnknown && createCheckPending && Object.keys(filters).length === 0) {
          setCreateCheckPending(false);
          setCreateListChecked(true);
        }
        return;
      }
      const results = await Promise.all(
        activeStatuses.map(
          async status =>
            [status, await taskApi.list(project.id, lanePages[status], { ...filters, status }, controller.signal, sort)] as const,
        ),
      );
      if (!current() || controller.signal.aborted) return;
      const nextLanePages = { ...lanePages };
      let pageChanged = false;
      results.forEach(([status, result]) => {
        const lastPage = Math.max(0, result.totalPages - 1);
        if (nextLanePages[status] > lastPage) {
          nextLanePages[status] = lastPage;
          pageChanged = true;
        }
      });
      if (pageChanged) {
        setLanePages(nextLanePages);
        return;
      }
      const next = blankLanes();
      results.forEach(([status, result]) => {
        next[status] = result;
      });
      setLanes(next);
      setLoadedKey(loadKey);
      setLoadState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      const failure = requestState(error);
      if (failure === 'denied' || failure === 'expired') {
        setPageData(blankPage(page));
        setLanes(blankLanes());
      }
      setLoadedKey(loadKey);
      setLoadState(failure);
    }
  }, [
    project.id,
    page,
    filters,
    sort,
    view,
    activeStatuses.join(','),
    lanePages.TODO,
    lanePages.IN_PROGRESS,
    lanePages.REVIEW,
    lanePages.DONE,
    loadKey,
    createUnknown,
    createCheckPending,
  ]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load, ownerKey]);

  useEffect(() => {
    const saved = accountId
      ? (draftState.get(accountId, 'task-create', String(project.id)) as Partial<TaskFormValues> | undefined)
      : undefined;
    setCreateValues({ ...blankTaskForm(), ...saved });
    setCreateOwner(accountId);
    const unknown = accountId ? Boolean(draftState.get(accountId, 'task-create-uncertain', String(project.id))?.unknown) : false;
    setCreateOpen(unknown);
    setCreateErrors({});
    setCreateState('ready');
    setCreateUnknown(unknown);
    setCreateCheckPending(false);
    setCreateListChecked(false);
    createBusyRef.current = false;
    setFilters(current => (Object.keys(current).length ? {} : current));
    setPage(0);
    setLanePages(current =>
      Object.values(current).some(pageNumber => pageNumber !== 0) ? { TODO: 0, IN_PROGRESS: 0, REVIEW: 0, DONE: 0 } : current,
    );
  }, [accountId, project.id]);

  useEffect(() => () => abortRef.current?.abort(), [accountId, project.id]);

  const updateCreateDraft = (next: TaskFormValues) => {
    setCreateValues(next);
    setCreateOwner(accountId);
    setCreateErrors({});
    if (accountId) draftState.set(accountId, 'task-create', String(project.id), next);
  };

  const applyFilter = (next: TaskFilters) => {
    setFilters(next);
    setPage(0);
    setLanePages({ TODO: 0, IN_PROGRESS: 0, REVIEW: 0, DONE: 0 });
    setMobileLane(next.status || 'TODO');
  };

  const createTask = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!canCreate || createBusyRef.current || createUnknown) return;
    const validation = validateTaskForm(createForm, participants, project.deadline);
    setCreateErrors(validation);
    if (Object.keys(validation).length) {
      setCreateState('error');
      return;
    }
    createBusyRef.current = true;
    setCreateState('loading');
    const current = sessionRef.current.current();
    try {
      await taskApi.create({
        projectId: project.id,
        title: createForm.title.trim(),
        description: createForm.description.trim(),
        assigneeId: Number(createForm.assigneeId),
        priority: createForm.priority,
        deadline: createForm.deadline,
      });
      if (!current()) return;
      setCreateOpen(false);
      setCreateValues(blankTaskForm());
      setCreateErrors({});
      setCreateState('ready');
      if (accountId) {
        draftState.delete(accountId, 'task-create', String(project.id));
        draftState.delete(accountId, 'task-create-uncertain', String(project.id));
      }
      setCreateUnknown(false);
      setCreateListChecked(false);
      onChanged();
      await load();
    } catch (error) {
      if (!current()) return;
      const next = requestState(error, true);
      setCreateErrors(taskFieldErrors(error));
      setCreateState(next);
      if (next === 'unknown') {
        setCreateUnknown(true);
        setCreateListChecked(false);
        setCreateCheckPending(false);
        if (accountId) draftState.set(accountId, 'task-create-uncertain', String(project.id), { unknown: true });
        await load();
      } else if (next === 'conflict') {
        await load();
      }
    } finally {
      if (current()) createBusyRef.current = false;
    }
  };

  const statusLabel = (status: TaskStatus) => taskText(locale, `status${status}`);
  const priorityLabel = (priority: TaskPriority) => taskText(locale, `priority${priority}`);
  const openTask = (task: TaskDTO) => {
    const next = new URLSearchParams(searchParams);
    next.set('task', String(task.id));
    setSearchParams(next);
  };
  const closeTask = () => {
    const next = new URLSearchParams(searchParams);
    next.delete('task');
    setSearchParams(next, { replace: true });
  };
  const changePage = (nextPage: number) => setPage(Math.max(0, nextPage));
  const changeLanePage = (status: TaskStatus, nextPage: number) =>
    setLanePages(current => ({ ...current, [status]: Math.max(0, nextPage) }));
  const checkUnknownCreate = () => {
    setCreateListChecked(false);
    setCreateCheckPending(true);
    setView('list');
    setFilters({});
    setPage(0);
    setLanePages({ TODO: 0, IN_PROGRESS: 0, REVIEW: 0, DONE: 0 });
  };
  const allowCreateAfterCheck = () => {
    if (!createListChecked || !accountId) return;
    draftState.delete(accountId, 'task-create-uncertain', String(project.id));
    setCreateUnknown(false);
    setCreateListChecked(false);
    setCreateOpen(true);
    setCreateState('ready');
  };

  return (
    <TaskQueryGate
      hasQuery={hasTaskQuery}
      task={taskQuery.selectedTask}
      project={project}
      canWrite={canWrite}
      canWriteAttachments={canWriteAttachments}
      isLeader={isLeader}
      participants={participants}
      locale={locale}
      state={taskQuery.state}
      retry={() => setDeepLinkRetry(retry => retry + 1)}
      onClose={closeTask}
      onChanged={() => {
        onChanged();
        void load();
      }}
    >
      <section className="cf-task-board" aria-labelledby="cf-task-heading">
        <header className="cf-task-board-head">
          <div>
            <p className="cf-task-identity">{project.title}</p>
            <h2 id="cf-task-heading">{taskText(locale, 'tasks')}</h2>
          </div>
          <div className="cf-task-view-switch" role="group" aria-label={taskText(locale, 'tasks')}>
            <button type="button" aria-pressed={view === 'board'} onClick={() => setView('board')}>
              {taskText(locale, 'board')}
            </button>
            <button type="button" aria-pressed={view === 'list'} onClick={() => setView('list')}>
              {taskText(locale, 'list')}
            </button>
          </div>
          {canCreate && !createOpen && (
            <button type="button" className="cf-task-primary" onClick={() => setCreateOpen(true)}>
              {taskText(locale, 'createTask')}
            </button>
          )}
        </header>

        <div className="cf-task-filters" aria-label={taskText(locale, 'filterTasks')}>
          <label htmlFor="cf-task-status-filter">{taskText(locale, 'status')}</label>
          <select
            id="cf-task-status-filter"
            value={filters.status || ''}
            onChange={event => applyFilter({ ...filters, status: (event.target.value || undefined) as TaskStatus | undefined })}
          >
            <option value="">{taskText(locale, 'allStatuses')}</option>
            {statuses.map(status => (
              <option key={status} value={status}>
                {statusLabel(status)}
              </option>
            ))}
          </select>
          <label htmlFor="cf-task-priority-filter">{taskText(locale, 'priority')}</label>
          <select
            id="cf-task-priority-filter"
            value={filters.priority || ''}
            onChange={event => applyFilter({ ...filters, priority: (event.target.value || undefined) as TaskPriority | undefined })}
          >
            <option value="">{taskText(locale, 'allPriorities')}</option>
            {priorities.map(priority => (
              <option key={priority} value={priority}>
                {priorityLabel(priority)}
              </option>
            ))}
          </select>
          <label htmlFor="cf-task-assignee-filter">{taskText(locale, 'assignee')}</label>
          <select
            id="cf-task-assignee-filter"
            value={filters.assigneeId || ''}
            onChange={event => applyFilter({ ...filters, assigneeId: Number(event.target.value) || undefined })}
          >
            <option value="">{taskText(locale, 'allAssignees')}</option>
            {participants.map(person => (
              <option key={person.id} value={person.id}>
                {taskName(person)}
              </option>
            ))}
          </select>
          <label htmlFor="cf-task-sort">{taskText(locale, 'sortBy')}</label>
          <select
            id="cf-task-sort"
            value={sort}
            onChange={event => {
              setSort(event.target.value as SortOption);
              setPage(0);
              setLanePages({ TODO: 0, IN_PROGRESS: 0, REVIEW: 0, DONE: 0 });
            }}
          >
            {sortOptions.map(option => (
              <option key={option} value={option}>
                {taskText(
                  locale,
                  option.startsWith('deadline')
                    ? 'sortDeadline'
                    : option.startsWith('title')
                      ? 'sortTitle'
                      : option.startsWith('priority')
                        ? 'sortPriority'
                        : 'sortStatus',
                )}
              </option>
            ))}
          </select>
          {hasFilters && (
            <button type="button" className="cf-task-clear" onClick={() => applyFilter({})}>
              {taskText(locale, 'clearFilters')}
            </button>
          )}
        </div>

        {canWrite && !canCreate && <p className="cf-task-read-only">{taskText(locale, 'notEditable')}</p>}
        <RequestState state={visibleState} retry={load} />

        {visibleState === 'ready' && view === 'list' && (
          <>
            <p className="cf-task-server-total">
              {visiblePage.totalElements} {taskText(locale, 'taskCount')}
            </p>
            <div className="cf-task-list" role="list">
              {visiblePage.content.map((task, index) => (
                <div className="cf-task-row-item" role="listitem" key={task.id}>
                  <button className="cf-task-row" type="button" onClick={() => openTask(task)} aria-label={task.title}>
                    <span className="cf-task-row-number">{String(visiblePage.page * visiblePage.size + index + 1).padStart(2, '0')}</span>
                    <span className="cf-task-row-main">
                      <strong>{task.title}</strong>
                      <small>{taskName(task.assignee)}</small>
                    </span>
                    <span className={`cf-task-status cf-task-status-${task.status.toLowerCase()}`}>{statusLabel(task.status)}</span>
                    <span>{priorityLabel(task.priority)}</span>
                    <time dateTime={task.deadline}>{formatLocalDate(task.deadline, locale)}</time>
                  </button>
                </div>
              ))}
            </div>
            {visiblePage.totalElements === 0 && <p className="cf-task-empty">{taskText(locale, hasFilters ? 'noResults' : 'noTasks')}</p>}
            {canPageList && (
              <nav className="cf-task-pager" aria-label={taskText(locale, 'tasks')}>
                <button type="button" disabled={visiblePage.page <= 0} onClick={() => changePage(visiblePage.page - 1)}>
                  {taskText(locale, 'previous')}
                </button>
                <span>
                  {taskText(locale, 'page')} {visiblePage.page + 1} {taskText(locale, 'of')} {visiblePage.totalPages}
                </span>
                <span>
                  {taskText(locale, 'showing', {
                    from: visiblePage.page * visiblePage.size + 1,
                    to: Math.min((visiblePage.page + 1) * visiblePage.size, visiblePage.totalElements),
                    total: visiblePage.totalElements,
                  })}
                </span>
                <button
                  type="button"
                  disabled={visiblePage.page + 1 >= visiblePage.totalPages}
                  onClick={() => changePage(visiblePage.page + 1)}
                >
                  {taskText(locale, 'next')}
                </button>
              </nav>
            )}
          </>
        )}

        {visibleState === 'ready' && view === 'board' && (
          <>
            <p className="cf-task-board-total">
              {activeStatuses.reduce((total, status) => total + visibleLanes[status].totalElements, 0)} {taskText(locale, 'taskCount')}
            </p>
            <div className="cf-task-mobile-lane">
              <label htmlFor="cf-task-mobile-lane">{taskText(locale, 'boardColumn')}</label>
              <select id="cf-task-mobile-lane" value={mobileLane} onChange={event => setMobileLane(event.target.value as TaskStatus)}>
                {activeStatuses.map(status => (
                  <option key={status} value={status}>
                    {statusLabel(status)}
                  </option>
                ))}
              </select>
            </div>
            <div className={`cf-task-lanes${filters.status ? ' cf-task-lanes-filtered' : ''}`}>
              {activeStatuses.map(status => {
                const data = visibleLanes[status];
                return (
                  <section
                    className="cf-task-lane"
                    key={status}
                    data-mobile-active={mobileLane === status}
                    aria-labelledby={`cf-task-lane-${status}`}
                  >
                    <header>
                      <h3 id={`cf-task-lane-${status}`}>{statusLabel(status)}</h3>
                      <strong>{data.totalElements}</strong>
                    </header>
                    {data.content.map(task => (
                      <button type="button" className="cf-task-card" key={task.id} onClick={() => openTask(task)} aria-label={task.title}>
                        <strong>{task.title}</strong>
                        <span>{taskName(task.assignee)}</span>
                        <span className={`cf-task-priority cf-task-priority-${task.priority.toLowerCase()}`}>
                          {priorityLabel(task.priority)}
                        </span>
                        <time dateTime={task.deadline}>{formatLocalDate(task.deadline, locale)}</time>
                      </button>
                    ))}
                    {data.totalElements === 0 && <p className="cf-task-lane-empty">{taskText(locale, 'noTasksInColumn')}</p>}
                    {data.totalPages > 1 && (
                      <nav className="cf-task-lane-pager" aria-label={`${statusLabel(status)} · ${taskText(locale, 'page')}`}>
                        <button type="button" disabled={data.page <= 0} onClick={() => changeLanePage(status, data.page - 1)}>
                          {taskText(locale, 'previous')}
                        </button>
                        <span>
                          {taskText(locale, 'page')} {data.page + 1} {taskText(locale, 'of')} {data.totalPages}
                        </span>
                        <button
                          type="button"
                          disabled={data.page + 1 >= data.totalPages}
                          onClick={() => changeLanePage(status, data.page + 1)}
                        >
                          {taskText(locale, 'next')}
                        </button>
                      </nav>
                    )}
                  </section>
                );
              })}
            </div>
          </>
        )}

        {createOpen && (
          <section className="cf-task-editor" aria-labelledby="cf-task-create-heading">
            <h3 id="cf-task-create-heading">{taskText(locale, 'createTask')}</h3>
            <form onSubmit={createTask} noValidate>
              <TaskFormFields
                locale={locale}
                values={createForm}
                participants={participants}
                errors={createErrors}
                onChange={updateCreateDraft}
                disabled={createState === 'loading'}
              />
              {createUnknown && (
                <div className="cf-task-unknown" role="alert">
                  <p>{taskText(locale, 'unknownCreate')}</p>
                  <p>{taskText(locale, createListChecked ? 'unknownListChecked' : 'unknownBlocked')}</p>
                  {createListChecked ? (
                    <button type="button" onClick={allowCreateAfterCheck}>
                      {taskText(locale, 'allowCreateRetry')}
                    </button>
                  ) : (
                    <button type="button" disabled={createCheckPending} onClick={checkUnknownCreate}>
                      {taskText(locale, 'checkTaskList')}
                    </button>
                  )}
                </div>
              )}
              {createState === 'conflict' && <p role="alert">{taskText(locale, 'conflictDetails')}</p>}
              {createState === 'error' && Object.keys(createErrors).length === 0 && <p role="alert">{taskText(locale, 'fieldInvalid')}</p>}
              {['denied', 'expired'].includes(createState) && <RequestState state={createState} />}
              <div className="cf-task-form-actions">
                <button
                  type="submit"
                  className="cf-task-primary"
                  disabled={createState === 'loading' || createUnknown || !canCreate || participants.length === 0}
                >
                  {taskText(locale, 'createTask')}
                </button>
                <button
                  type="button"
                  className="cf-task-secondary"
                  disabled={createState === 'loading'}
                  onClick={() => setCreateOpen(false)}
                >
                  {taskText(locale, 'cancel')}
                </button>
              </div>
            </form>
          </section>
        )}
      </section>
    </TaskQueryGate>
  );
};
