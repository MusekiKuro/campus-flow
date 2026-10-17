import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, PageProjectSummaryDTO, ProjectStatus } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { draftState } from '../shared/draft-state';
import { useTeamSession } from '../teams/team-session';
import { mentorText, type MentorCopyKey } from './mentor-copy';
import { mentorApi } from './mentor-api';
import './mentor.scss';

export type MentorQueue = 'all' | 'submitted' | 'review';

const defaultStatus = (queue: MentorQueue): ProjectStatus | '' => (queue === 'all' ? '' : queue === 'review' ? 'REVIEW' : 'SUBMITTED');

const projectStatuses: ProjectStatus[] = ['DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'IN_PROGRESS', 'REVIEW', 'COMPLETED'];
const statusCopyKey: Record<ProjectStatus, MentorCopyKey> = {
  DRAFT: 'statusDRAFT',
  SUBMITTED: 'statusSubmitted',
  APPROVED: 'statusAPPROVED',
  REJECTED: 'statusREJECTED',
  IN_PROGRESS: 'statusIN_PROGRESS',
  REVIEW: 'statusReview',
  COMPLETED: 'statusCOMPLETED',
};

export const MentorProjects = ({ queue }: { queue: MentorQueue }) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, -300);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const [filter, setFilter] = useState<{ queue: MentorQueue; status: ProjectStatus | '' }>(() => ({ queue, status: defaultStatus(queue) }));
  const selectedStatus = filter.queue === queue ? filter.status : defaultStatus(queue);
  const [page, setPage] = useState(0);
  const [searchDraft, setSearchDraft] = useState('');
  const [search, setSearch] = useState('');
  const [pageData, setPageData] = useState<PageProjectSummaryDTO>();
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const abortRef = useRef<AbortController | undefined>(undefined);
  const statusFilter = selectedStatus || undefined;
  const requestKey = `${accountId}:${role}:${locale}:${queue}:${statusFilter || ''}:${page}:${search}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';
  const visibleData = loadedKey === requestKey ? pageData : undefined;

  useEffect(() => {
    const saved = accountId ? (draftState.get(accountId, 'mentor-search', queue) as { value?: string } | undefined) : undefined;
    setSearchDraft(saved?.value || '');
    setSearch(saved?.value?.trim() || '');
    setPage(0);
    setFilter({ queue, status: defaultStatus(queue) });
  }, [accountId, queue]);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    if (role !== 'MENTOR' || !accountId) {
      setPageData(undefined);
      setLoadedKey(requestKey);
      setState('denied');
      return;
    }
    try {
      const filters = { ...(statusFilter ? { status: statusFilter } : {}), ...(search ? { search } : {}) };
      const next = await mentorApi.listProjects(page, filters, controller.signal);
      if (!current() || controller.signal.aborted) return;
      setPageData(next);
      setLoadedKey(requestKey);
      setState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setPageData(undefined);
      setLoadedKey(requestKey);
      setState(requestState(error));
    }
  }, [accountId, role, page, search, statusFilter, requestKey]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load, locale]);

  const applySearch = (event: React.FormEvent) => {
    event.preventDefault();
    const next = searchDraft.trim();
    if (accountId) draftState.set(accountId, 'mentor-search', queue, { value: searchDraft });
    setPage(0);
    setSearch(next);
  };

  const changeStatus = (value: string) => {
    const next = value === '' ? '' : (value as ProjectStatus);
    setFilter({ queue, status: next });
    setPage(0);
  };

  const title = mentorText(locale, queue === 'all' ? 'titleAssigned' : selectedStatus === 'REVIEW' ? 'titleReview' : 'titleSubmitted');
  const selectedReviewStatus = selectedStatus === 'REVIEW';
  return (
    <section className="cf-page cf-mentor">
      <header className="cf-mentor-head">
        <div>
          <h1>
            <CfIcon name="review" size={28} />
            {title}
          </h1>
        </div>
        <nav className="cf-mentor-queues" aria-label={mentorText(locale, 'mentorNavigation')}>
          <Link aria-current={queue === 'all' ? 'page' : undefined} to="/mentor/projects">
            {mentorText(locale, 'assignedQueue')}
          </Link>
          <Link aria-current={queue !== 'all' ? 'page' : undefined} to="/mentor/reviews">
            {mentorText(locale, 'reviewQueue')}
          </Link>
        </nav>
      </header>
      {queue !== 'all' && (
        <nav className="cf-mentor-review-tabs" aria-label={mentorText(locale, 'reviewQueues')}>
          <button type="button" aria-pressed={!selectedReviewStatus} onClick={() => changeStatus('SUBMITTED')}>
            {mentorText(locale, 'submittedQueue')}
          </button>
          <button type="button" aria-pressed={selectedReviewStatus} onClick={() => changeStatus('REVIEW')}>
            {mentorText(locale, 'reviewQueue')}
          </button>
        </nav>
      )}
      <form className="cf-mentor-search" onSubmit={applySearch}>
        <label htmlFor="cf-mentor-search">{mentorText(locale, 'searchLabel')}</label>
        <div>
          <input id="cf-mentor-search" type="search" value={searchDraft} onChange={event => setSearchDraft(event.target.value)} />
          <button type="submit">{mentorText(locale, 'search')}</button>
        </div>
        {queue === 'all' && (
          <label className="cf-mentor-status-filter">
            <span>{mentorText(locale, 'statusFilter')}</span>
            <select
              aria-label={mentorText(locale, 'statusFilter')}
              value={selectedStatus}
              onChange={event => changeStatus(event.target.value)}
            >
              <option value="">{mentorText(locale, 'allStatuses')}</option>
              {projectStatuses.map(status => (
                <option key={status} value={status}>
                  {mentorText(locale, statusCopyKey[status])}
                </option>
              ))}
            </select>
          </label>
        )}
      </form>
      <div className="cf-mentor-count" aria-live="polite">
        {visibleData ? `${mentorText(locale, 'totalProjects')}: ${visibleData.totalElements}` : ''}
      </div>
      {visibleState !== 'ready' && (
        <p className="cf-mentor-state" role={visibleState === 'loading' ? 'status' : 'alert'}>
          {visibleState === 'loading'
            ? mentorText(locale, 'loading')
            : visibleState === 'expired'
              ? mentorText(locale, 'expired')
              : visibleState === 'denied'
                ? mentorText(locale, 'denied')
                : mentorText(locale, 'loadError')}
          {['error', 'conflict', 'unknown'].includes(visibleState) && (
            <button type="button" className="cf-mentor-inline" onClick={() => void load()}>
              {mentorText(locale, 'retry')}
            </button>
          )}
        </p>
      )}
      {visibleState === 'ready' && (
        <>
          {visibleData?.content.length ? (
            <ol className="cf-mentor-projects">
              {visibleData.content.map((item, index) => {
                const inEvaluation = item.status === 'REVIEW';
                return (
                  <li className="cf-mentor-project" key={item.id}>
                    <span className="cf-mentor-index">{String(page * visibleData.size + index + 1).padStart(2, '0')}</span>
                    <div className="cf-mentor-project-copy">
                      <Link className="cf-mentor-project-title" to={`/projects/${item.id}/overview`}>
                        {item.title}
                      </Link>
                      <p>{item.teamName}</p>
                      <span className="cf-mentor-status">{mentorText(locale, statusCopyKey[item.status])}</span>
                    </div>
                    <Link className="cf-mentor-open" to={`/projects/${item.id}/${inEvaluation ? 'evaluation' : 'overview'}`}>
                      {inEvaluation ? mentorText(locale, 'openEvaluation') : mentorText(locale, 'openProject')}
                      <span aria-hidden="true"> ↗</span>
                    </Link>
                  </li>
                );
              })}
            </ol>
          ) : (
            <p className="cf-mentor-empty">{mentorText(locale, 'empty')}</p>
          )}
          <nav className="cf-mentor-pager" aria-label={mentorText(locale, 'page')}>
            <button type="button" disabled={page <= 0} onClick={() => setPage(value => Math.max(0, value - 1))}>
              {mentorText(locale, 'previous')}
            </button>
            <span>
              {mentorText(locale, 'page')} {page + 1} / {Math.max(visibleData?.totalPages || 0, 1)}
            </span>
            <button type="button" disabled={!visibleData || page + 1 >= visibleData.totalPages} onClick={() => setPage(value => value + 1)}>
              {mentorText(locale, 'next')}
            </button>
          </nav>
        </>
      )}
    </section>
  );
};
