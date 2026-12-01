import React, { useCallback, useEffect, useRef, useState } from 'react';
import axios from 'axios';
import { useAppSelector } from 'app/config/store';
import type {
  AdminUserDTO,
  Locale,
  PageAdminUserDTO,
  PageProjectSummaryDTO,
  ProjectFilter,
  ProjectStatus,
  ProjectSummaryDTO,
} from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { draftState } from '../shared/draft-state';
import { message } from '../shared/locale';
import { useTeamSession } from '../teams/team-session';
import { adminAnalyticsApi } from './admin-analytics-api';
import { analyticsText } from './admin-analytics-copy';
import { assignmentText, projectStatusText } from './project-assignment-copy';
import { projectAssignmentApi } from './project-assignment-api';
import './project-assignment.scss';

type Queue = 'unassigned' | 'assigned';
type RowFeedback = { state: State; text: string; observed?: ProjectSummaryDTO };

const statuses: ProjectStatus[] = ['DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'IN_PROGRESS', 'REVIEW', 'COMPLETED'];
const mentorName = (mentor?: { firstName: string; lastName: string }): string =>
  mentor ? `${mentor.firstName} ${mentor.lastName}`.trim() : '';
const fieldInvalid = (error: unknown): boolean => axios.isAxiosError(error) && error.response?.status === 400;

export const AdminProjectAssignments = () => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const projectsSession = useTeamSession(accountId, -401);
  const mentorsSession = useTeamSession(accountId, -402);
  const projectsSessionRef = useRef(projectsSession);
  const mentorsSessionRef = useRef(mentorsSession);
  projectsSessionRef.current = projectsSession;
  mentorsSessionRef.current = mentorsSession;
  const [queue, setQueue] = useState<Queue>('unassigned');
  const [page, setPage] = useState(0);
  const [searchDraft, setSearchDraft] = useState('');
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<ProjectStatus | ''>('');
  const [projects, setProjects] = useState<PageProjectSummaryDTO>();
  const [projectState, setProjectState] = useState<State>('loading');
  const [loadedProjectKey, setLoadedProjectKey] = useState('');
  const [mentorPage, setMentorPage] = useState(0);
  const [mentors, setMentors] = useState<PageAdminUserDTO>();
  const [mentorState, setMentorState] = useState<State>('loading');
  const [mentorLoad, setMentorLoad] = useState<Record<number, { active: number; pending: number }>>({});
  const [loadedMentorKey, setLoadedMentorKey] = useState('');
  const [selections, setSelections] = useState<Record<number, string>>({});
  const [selectedMentors, setSelectedMentors] = useState<Record<number, AdminUserDTO>>({});
  const [feedback, setFeedback] = useState<Record<number, RowFeedback>>({});
  const [versions, setVersions] = useState<Record<number, number>>({});
  const [busyProjectId, setBusyProjectId] = useState<number>();
  const [exportBusy, setExportBusy] = useState(false);
  const [exportError, setExportError] = useState(false);
  const busyRef = useRef(false);
  const projectAbortRef = useRef<AbortController | undefined>(undefined);
  const mentorAbortRef = useRef<AbortController | undefined>(undefined);
  const projectFilter: ProjectFilter = {
    mentorAssigned: queue === 'assigned',
    ...(search ? { search } : {}),
    ...(statusFilter ? { status: statusFilter } : {}),
  };
  const projectKey = `${accountId}:${role}:${locale}:${queue}:${page}:${search}:${statusFilter}`;
  const mentorKey = `${accountId}:${role}:${locale}:${mentorPage}`;
  const visibleProjectState = loadedProjectKey === projectKey ? projectState : 'loading';
  const visibleMentorState = loadedMentorKey === mentorKey ? mentorState : 'loading';
  const visibleProjects = loadedProjectKey === projectKey ? projects : undefined;
  const visibleMentors = loadedMentorKey === mentorKey ? mentors : undefined;
  const liveScopeRef = useRef('');
  liveScopeRef.current = `${accountId}:${role}:${locale}`;

  useEffect(() => {
    const saved = accountId
      ? (draftState.get(accountId, 'project-assignments-search', 'filters') as { value?: string } | undefined)
      : undefined;
    setSearchDraft(saved?.value || '');
    setSearch(saved?.value?.trim() || '');
    setPage(0);
    setSelections({});
    setSelectedMentors({});
    setFeedback({});
    setVersions({});
  }, [accountId]);

  const loadProjects = useCallback(async () => {
    projectAbortRef.current?.abort();
    const controller = new AbortController();
    projectAbortRef.current = controller;
    const current = projectsSessionRef.current.capture();
    setProjectState('loading');
    if (role !== 'ADMIN' || !accountId) {
      setProjects(undefined);
      setLoadedProjectKey(projectKey);
      setProjectState('denied');
      return;
    }
    try {
      const next = await projectAssignmentApi.listProjects(page, projectFilter, controller.signal);
      if (!current() || controller.signal.aborted || liveScopeRef.current !== `${accountId}:${role}:${locale}`) return;
      setProjects(next);
      setLoadedProjectKey(projectKey);
      setProjectState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted || liveScopeRef.current !== `${accountId}:${role}:${locale}`) return;
      setProjects(undefined);
      setLoadedProjectKey(projectKey);
      setProjectState(requestState(error));
    }
  }, [accountId, role, locale, page, projectFilter.mentorAssigned, projectFilter.search, projectFilter.status, projectKey]);

  const loadMentors = useCallback(async () => {
    mentorAbortRef.current?.abort();
    const controller = new AbortController();
    mentorAbortRef.current = controller;
    const current = mentorsSessionRef.current.capture();
    setMentorState('loading');
    if (role !== 'ADMIN' || !accountId) {
      setMentors(undefined);
      setLoadedMentorKey(mentorKey);
      setMentorState('denied');
      return;
    }
    try {
      const next = await projectAssignmentApi.listMentors(mentorPage, controller.signal);
      if (!current() || controller.signal.aborted || liveScopeRef.current !== `${accountId}:${role}:${locale}`) return;
      setMentors(next);
      setLoadedMentorKey(mentorKey);
      setMentorState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted || liveScopeRef.current !== `${accountId}:${role}:${locale}`) return;
      setMentors(undefined);
      setLoadedMentorKey(mentorKey);
      setMentorState(requestState(error));
    }
  }, [accountId, role, locale, mentorPage, mentorKey]);

  useEffect(() => {
    void loadProjects();
    return () => projectAbortRef.current?.abort();
  }, [loadProjects]);
  useEffect(() => {
    if (role !== 'ADMIN' || !accountId) return undefined;
    // The workload hint is optional: a failed analytics read must never block assignment.
    const controller = new AbortController();
    adminAnalyticsApi
      .mentors(controller.signal)
      .then(result =>
        setMentorLoad(
          Object.fromEntries(result.mentors.map(row => [row.userId, { active: row.activeCount, pending: row.pendingReviewCount }])),
        ),
      )
      .catch(() => setMentorLoad({}));
    return () => controller.abort();
  }, [accountId, role]);
  useEffect(() => {
    void loadMentors();
    return () => mentorAbortRef.current?.abort();
  }, [loadMentors]);

  const applySearch = (event: React.FormEvent) => {
    event.preventDefault();
    const next = searchDraft.trim();
    if (accountId) draftState.set(accountId, 'project-assignments-search', 'filters', { value: searchDraft });
    setPage(0);
    setSearch(next);
  };
  const setQueueFilter = (next: Queue) => {
    setQueue(next);
    setPage(0);
  };
  const updateSelection = (projectId: number, value: string) => {
    setSelections(previous => ({ ...previous, [projectId]: value }));
    setFeedback(previous => ({ ...previous, [projectId]: { state: 'ready', text: '' } }));
    const candidate = visibleMentors?.content.find(user => String(user.id) === value);
    if (candidate) setSelectedMentors(previous => ({ ...previous, [projectId]: candidate }));
  };

  const refreshProject = async (projectId: number, selectedId: number, expectedVersion: number, unknownWrite = true) => {
    const current = projectsSessionRef.current.current();
    const scope = `${accountId}:${role}:${locale}`;
    const controller = new AbortController();
    try {
      const fresh = await projectAssignmentApi.summary(projectId, controller.signal);
      if (!current() || liveScopeRef.current !== scope) return;
      setFeedback(previous => ({
        ...previous,
        [projectId]: { state: 'conflict', text: assignmentText(locale, 'conflict'), observed: fresh },
      }));
      if (unknownWrite && fresh.mentor?.id === selectedId && fresh.version > expectedVersion) {
        setFeedback(previous => ({
          ...previous,
          [projectId]: { state: 'ready', text: assignmentText(locale, 'success'), observed: fresh },
        }));
        setSelections(previous => ({ ...previous, [projectId]: '' }));
        setSelectedMentors(previous => {
          const next = { ...previous };
          delete next[projectId];
          return next;
        });
        setVersions(previous => ({ ...previous, [projectId]: fresh.version }));
        setProjects(
          currentPage =>
            currentPage && { ...currentPage, content: currentPage.content.map(item => (item.id === projectId ? fresh : item)) },
        );
        void loadProjects();
      } else if (
        unknownWrite &&
        fresh.version === expectedVersion &&
        (fresh.mentor?.id ?? undefined) === (visibleProjects?.content.find(item => item.id === projectId)?.mentor?.id ?? undefined)
      ) {
        setFeedback(previous => ({
          ...previous,
          [projectId]: { state: 'ready', text: assignmentText(locale, 'unchanged'), observed: fresh },
        }));
      }
    } catch (error) {
      if (!current() || liveScopeRef.current !== scope) return;
      const state = requestState(error);
      setFeedback(previous => ({
        ...previous,
        [projectId]: {
          state: state === 'error' ? 'unknown' : state,
          text:
            state === 'expired'
              ? assignmentText(locale, 'expired')
              : state === 'denied'
                ? assignmentText(locale, 'denied')
                : assignmentText(locale, 'unknown'),
        },
      }));
    }
  };

  const assign = async (project: ProjectSummaryDTO) => {
    if (busyRef.current || role !== 'ADMIN' || project.status === 'COMPLETED') return;
    const chosenId = Number(selections[project.id]);
    if (!Number.isSafeInteger(chosenId) || chosenId < 1 || visibleMentorState !== 'ready') {
      setFeedback(previous => ({ ...previous, [project.id]: { state: 'error', text: assignmentText(locale, 'required') } }));
      return;
    }
    if (chosenId === project.mentor?.id) return;
    busyRef.current = true;
    setBusyProjectId(project.id);
    setFeedback(previous => ({ ...previous, [project.id]: { state: 'loading', text: '' } }));
    const current = projectsSessionRef.current.current();
    const scope = `${accountId}:${role}:${locale}`;
    const expectedVersion = versions[project.id] ?? project.version;
    try {
      const updated = await projectAssignmentApi.assign(project.id, { mentorId: chosenId, expectedVersion });
      if (!current() || liveScopeRef.current !== scope) return;
      setProjects(
        currentPage =>
          currentPage && { ...currentPage, content: currentPage.content.map(item => (item.id === project.id ? updated : item)) },
      );
      setVersions(previous => ({ ...previous, [project.id]: updated.version }));
      setFeedback(previous => ({ ...previous, [project.id]: { state: 'ready', text: '' } }));
      setSelections(previous => ({ ...previous, [project.id]: '' }));
      setSelectedMentors(previous => {
        const next = { ...previous };
        delete next[project.id];
        return next;
      });
      void loadProjects();
    } catch (error) {
      if (!current() || liveScopeRef.current !== scope) return;
      const state = requestState(error, true);
      if (state === 'conflict') {
        setFeedback(previous => ({ ...previous, [project.id]: { state, text: assignmentText(locale, 'conflict') } }));
        void refreshProject(project.id, chosenId, expectedVersion, false);
      } else if (state === 'unknown') {
        setFeedback(previous => ({ ...previous, [project.id]: { state, text: assignmentText(locale, 'unknown') } }));
        void refreshProject(project.id, chosenId, expectedVersion);
      } else {
        setFeedback(previous => ({
          ...previous,
          [project.id]: {
            state,
            text: fieldInvalid(error)
              ? assignmentText(locale, 'required')
              : state === 'expired'
                ? assignmentText(locale, 'expired')
                : state === 'denied'
                  ? assignmentText(locale, 'denied')
                  : assignmentText(locale, 'actionError'),
          },
        }));
      }
    } finally {
      busyRef.current = false;
      setBusyProjectId(undefined);
    }
  };

  const reconcile = (projectId: number) => {
    const detail = feedback[projectId]?.observed;
    if (!detail) return;
    setVersions(previous => ({ ...previous, [projectId]: detail.version }));
    setFeedback(previous => ({ ...previous, [projectId]: { state: 'ready', text: '' } }));
    setProjects(
      currentPage => currentPage && { ...currentPage, content: currentPage.content.map(item => (item.id === projectId ? detail : item)) },
    );
  };

  const handleExportCsv = async () => {
    if (exportBusy) return;
    setExportBusy(true);
    setExportError(false);
    try {
      await projectAssignmentApi.exportGradesCsv(locale, { status: statusFilter });
    } catch {
      setExportError(true);
    } finally {
      setExportBusy(false);
    }
  };

  if (role !== 'ADMIN') {
    const denied = visibleProjectState === 'expired' ? assignmentText(locale, 'expired') : assignmentText(locale, 'denied');
    return (
      <p className="cf-assignment-state" role="alert">
        {denied}
      </p>
    );
  }

  const rows = visibleProjects?.content || [];
  const mentorOptions = visibleMentors?.content || [];
  const projectErrorText =
    visibleProjectState === 'loading'
      ? assignmentText(locale, 'loading')
      : visibleProjectState === 'expired'
        ? assignmentText(locale, 'expired')
        : assignmentText(locale, 'denied');

  return (
    <section className="cf-page cf-project-assignments">
      <header className="cf-assignment-head">
        <div>
          <h1>
            <CfIcon name="user" size={28} />
            {assignmentText(locale, 'title')}
          </h1>
        </div>
        <div className="cf-assignment-queues" role="group" aria-label={assignmentText(locale, 'title')}>
          <button type="button" aria-pressed={queue === 'unassigned'} onClick={() => setQueueFilter('unassigned')}>
            {assignmentText(locale, 'unassigned')}
          </button>
          <button type="button" aria-pressed={queue === 'assigned'} onClick={() => setQueueFilter('assigned')}>
            {assignmentText(locale, 'assigned')}
          </button>
          <button type="button" className="cf-assignment-export-btn" disabled={exportBusy} onClick={() => void handleExportCsv()}>
            {exportBusy ? message(locale, 'exportGradesLoading') : message(locale, 'exportGradesCsv')}
          </button>
        </div>
      </header>
      {exportError && (
        <p className="cf-assignment-state" role="alert">
          {message(locale, 'exportGradesError')}
        </p>
      )}

      <div className="cf-assignment-filters">
        <form className="cf-assignment-search" onSubmit={applySearch}>
          <label htmlFor="cf-assignment-search">{assignmentText(locale, 'searchLabel')}</label>
          <div>
            <input id="cf-assignment-search" type="search" value={searchDraft} onChange={event => setSearchDraft(event.target.value)} />
            <button type="submit">{assignmentText(locale, 'search')}</button>
          </div>
        </form>
        <label className="cf-assignment-status-filter" htmlFor="cf-assignment-status">
          {assignmentText(locale, 'statusLabel')}
          <select
            id="cf-assignment-status"
            value={statusFilter}
            onChange={event => {
              setStatusFilter(event.target.value as ProjectStatus | '');
              setPage(0);
            }}
          >
            <option value="">{assignmentText(locale, 'anyStatus')}</option>
            {statuses.map(status => (
              <option key={status} value={status}>
                {projectStatusText(locale, status)}
              </option>
            ))}
          </select>
        </label>
      </div>

      <p className="cf-assignment-count" aria-live="polite">
        {visibleProjects ? `${visibleProjects.totalElements} ${assignmentText(locale, 'projects')}` : ''}
      </p>
      {visibleProjectState !== 'ready' && (
        <p className="cf-assignment-state" role={visibleProjectState === 'loading' ? 'status' : 'alert'}>
          {projectErrorText}
        </p>
      )}
      {visibleProjectState === 'ready' && (
        <>
          <section className="cf-assignment-candidates" aria-label={assignmentText(locale, 'mentorPage')}>
            {visibleMentorState !== 'ready' ? (
              <p className="cf-assignment-small-state" role={visibleMentorState === 'loading' ? 'status' : 'alert'}>
                {visibleMentorState === 'loading'
                  ? assignmentText(locale, 'loading')
                  : visibleMentorState === 'expired'
                    ? assignmentText(locale, 'expired')
                    : assignmentText(locale, 'denied')}
              </p>
            ) : (
              <>
                <span className="cf-assignment-candidate-total">
                  {visibleMentors?.totalElements ?? 0} {assignmentText(locale, 'mentors')}
                </span>
                {mentorOptions.length === 0 ? (
                  <p className="cf-assignment-small-state">{assignmentText(locale, 'noMentors')}</p>
                ) : (
                  <div className="cf-assignment-mentor-pager">
                    <button type="button" disabled={mentorPage <= 0} onClick={() => setMentorPage(value => Math.max(0, value - 1))}>
                      {assignmentText(locale, 'previousMentors')}
                    </button>
                    <span>
                      {assignmentText(locale, 'page')} {mentorPage + 1} / {Math.max(visibleMentors?.totalPages ?? 0, 1)}
                    </span>
                    <button
                      type="button"
                      disabled={!visibleMentors || mentorPage + 1 >= visibleMentors.totalPages}
                      onClick={() => setMentorPage(value => value + 1)}
                    >
                      {assignmentText(locale, 'nextMentors')}
                    </button>
                  </div>
                )}
              </>
            )}
          </section>
          {rows.length ? (
            <ol className="cf-assignment-list">
              {rows.map((item, index) => {
                const chosen = selections[item.id] || '';
                const selected = selectedMentors[item.id];
                const options =
                  selected && !mentorOptions.some(candidate => candidate.id === selected.id) ? [selected, ...mentorOptions] : mentorOptions;
                const feedbackItem = feedback[item.id];
                const blocked =
                  busyProjectId === item.id ||
                  feedbackItem?.state === 'conflict' ||
                  feedbackItem?.state === 'unknown' ||
                  feedbackItem?.state === 'denied' ||
                  feedbackItem?.state === 'expired';
                const currentName = mentorName(item.mentor);
                return (
                  <li className="cf-assignment-row" key={item.id}>
                    <span className="cf-assignment-index">{String(page * (visibleProjects?.size || 20) + index + 1).padStart(2, '0')}</span>
                    <div className="cf-assignment-project">
                      <h2>{item.title}</h2>
                      <p>{item.teamName}</p>
                      <span className="cf-assignment-status">{projectStatusText(locale, item.status)}</span>
                      <p className="cf-assignment-current">
                        <span>{assignmentText(locale, 'currentMentor')}: </span>
                        {currentName || assignmentText(locale, 'noMentor')}
                      </p>
                    </div>
                    {item.status === 'COMPLETED' ? (
                      <p className="cf-assignment-readonly">{assignmentText(locale, 'completedReadonly')}</p>
                    ) : (
                      <div className="cf-assignment-controls">
                        <label htmlFor={`cf-assignment-mentor-${item.id}`}>
                          {assignmentText(locale, 'assignLabel')}
                          {item.title}
                        </label>
                        <select
                          id={`cf-assignment-mentor-${item.id}`}
                          value={chosen}
                          disabled={visibleMentorState !== 'ready' || blocked}
                          onChange={event => updateSelection(item.id, event.target.value)}
                        >
                          <option value="">{assignmentText(locale, 'selectMentor')}</option>
                          {options.map(candidate => (
                            <option key={candidate.id} value={candidate.id}>
                              {candidate.firstName} {candidate.lastName}
                              {mentorLoad[candidate.id] &&
                                ` (${analyticsText(locale, 'loadHint', {
                                  active: mentorLoad[candidate.id].active,
                                  pending: mentorLoad[candidate.id].pending,
                                })})`}
                            </option>
                          ))}
                        </select>
                        <button
                          type="button"
                          disabled={blocked || visibleMentorState !== 'ready' || !chosen || Number(chosen) === item.mentor?.id}
                          onClick={() => void assign(item)}
                        >
                          {item.mentor ? assignmentText(locale, 'reassign') : assignmentText(locale, 'assign')}
                        </button>
                        {feedbackItem?.text && (
                          <p className="cf-assignment-feedback" role="alert">
                            {feedbackItem.text}
                          </p>
                        )}
                        {feedbackItem?.state === 'unknown' && (
                          <button
                            type="button"
                            className="cf-assignment-secondary"
                            onClick={() => void refreshProject(item.id, Number(chosen), versions[item.id] ?? item.version)}
                          >
                            {assignmentText(locale, 'retryRead')}
                          </button>
                        )}
                        {feedbackItem?.state === 'conflict' && feedbackItem.observed && (
                          <button type="button" className="cf-assignment-secondary" onClick={() => reconcile(item.id)}>
                            {assignmentText(locale, 'reconcile')}
                          </button>
                        )}
                        {feedbackItem?.state === 'conflict' && !feedbackItem.observed && (
                          <button
                            type="button"
                            className="cf-assignment-secondary"
                            onClick={() => void refreshProject(item.id, Number(chosen), versions[item.id] ?? item.version)}
                          >
                            {assignmentText(locale, 'retryRead')}
                          </button>
                        )}
                      </div>
                    )}
                  </li>
                );
              })}
            </ol>
          ) : (
            <p className="cf-assignment-empty">{assignmentText(locale, 'empty')}</p>
          )}
          <nav className="cf-assignment-project-pager" aria-label={assignmentText(locale, 'title')}>
            <button type="button" disabled={page <= 0} onClick={() => setPage(value => Math.max(0, value - 1))}>
              {assignmentText(locale, 'previousProjects')}
            </button>
            <span>
              {assignmentText(locale, 'page')} {page + 1} / {Math.max(visibleProjects?.totalPages || 0, 1)}
            </span>
            <button
              type="button"
              disabled={!visibleProjects || page + 1 >= visibleProjects.totalPages}
              onClick={() => setPage(value => value + 1)}
            >
              {assignmentText(locale, 'nextProjects')}
            </button>
          </nav>
        </>
      )}
    </section>
  );
};
