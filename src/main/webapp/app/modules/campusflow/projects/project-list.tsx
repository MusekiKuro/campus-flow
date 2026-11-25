import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { CategoryDTO, Locale, PageProjectSummaryDTO, ProjectFilter, ProjectStatus, TeamDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatLocalDate, message } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from '../teams/team-api';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';
import './projects.scss';

const statuses: ProjectStatus[] = ['DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'IN_PROGRESS', 'REVIEW', 'COMPLETED'];
const blankPage: PageProjectSummaryDTO = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };
const numberParam = (value: string | null): number | undefined => {
  if (!value || !/^\d+$/.test(value)) return undefined;
  const number = Number(value);
  return Number.isSafeInteger(number) && number > 0 ? number : undefined;
};
export const ProjectList = () => {
  const accountId = useAppSelector(s => s.authentication.account.id);
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId);
  const [searchParams, setSearchParams] = useSearchParams();
  const search = searchParams.get('search')?.trim() || '';
  const page = numberParam(searchParams.get('page')) ?? 0;
  const filters: ProjectFilter = {
    search: search || undefined,
    status: statuses.includes(searchParams.get('status') as ProjectStatus) ? (searchParams.get('status') as ProjectStatus) : undefined,
    categoryId: numberParam(searchParams.get('categoryId')),
    teamId: numberParam(searchParams.get('teamId')),
  };
  const [teams, setTeams] = useState<TeamDTO[]>([]);
  const [categories, setCategories] = useState<CategoryDTO[]>([]);
  const [pageData, setPageData] = useState<PageProjectSummaryDTO>(blankPage);
  const [query, setQuery] = useState(search);
  const [state, setState] = useState<State>('loading');
  const [loadedOwner, setLoadedOwner] = useState<number>();
  const [loadedQuery, setLoadedQuery] = useState('');
  const [loadGeneration, setLoadGeneration] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const queryKey = JSON.stringify([page, search, filters.status, filters.categoryId, filters.teamId]);
  const visibleState = loadedOwner === accountId && loadedQuery === queryKey ? state : 'loading';
  const hasFilters = Boolean(search || filters.status || filters.categoryId || filters.teamId);

  useEffect(() => setQuery(search), [search]);
  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const current = session.capture();
    setState('loading');
    try {
      const [result, ownTeams, activeCategories] = await Promise.all([
        projectApi.list(page, filters, controller.signal),
        teamApi.myTeams(),
        projectApi.categories(controller.signal),
      ]);
      if (!current() || controller.signal.aborted) return;
      const lastPage = Math.max(0, result.totalPages - 1);
      if (page > lastPage) {
        setSearchParams(
          previous => {
            const next = new URLSearchParams(previous);
            if (lastPage > 0) next.set('page', String(lastPage));
            else next.delete('page');
            return next;
          },
          { replace: true },
        );
        return;
      }
      setPageData(result);
      setTeams(ownTeams);
      setCategories(activeCategories);
      setLoadedOwner(accountId);
      setLoadedQuery(queryKey);
      setState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setPageData(blankPage);
      setLoadedOwner(accountId);
      setLoadedQuery(queryKey);
      setState(requestState(error));
    }
  }, [accountId, page, search, filters.status, filters.categoryId, filters.teamId, queryKey, setSearchParams, loadGeneration]);
  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load, locale]);

  const updateFilters = (updates: Partial<Record<'search' | 'status' | 'teamId' | 'categoryId', string>>) => {
    const next = new URLSearchParams(searchParams);
    for (const [key, value] of Object.entries(updates)) {
      if (value) next.set(key, value);
      else next.delete(key);
    }
    next.delete('page');
    setSearchParams(next);
  };
  const submitSearch = (event: React.FormEvent) => {
    event.preventDefault();
    updateFilters({ search: query.trim() });
  };
  const resetFilters = () => {
    setQuery('');
    setSearchParams({});
  };
  const setPage = (nextPage: number) => {
    const next = new URLSearchParams(searchParams);
    if (nextPage > 0) next.set('page', String(nextPage));
    else next.delete('page');
    setSearchParams(next);
  };
  const statusName = (status: ProjectStatus) => message(locale, `projectStatus${status}` as Parameters<typeof message>[1]);
  const canCreate = teams.some(team => team.leaderId === accountId && !team.closedAt);

  return (
    <section className="cf-page cf-projects">
      <header className="cf-project-head">
        <div>
          <p className="cf-eyebrow">CampusFlow</p>
          <h1>{message(locale, 'projects')}</h1>
        </div>
        {visibleState === 'ready' && canCreate && (
          <Link className="cf-primary" to="/projects/new">
            {message(locale, 'createProject')}
          </Link>
        )}
      </header>
      <form className="cf-project-filters" onSubmit={submitSearch}>
        <div className="cf-project-filter-field">
          <label htmlFor="cf-project-search">{message(locale, 'searchMyProjects')}</label>
          <div className="cf-project-search">
            <input id="cf-project-search" value={query} onChange={event => setQuery(event.target.value)} />
            <button type="submit">{message(locale, 'search')}</button>
          </div>
        </div>
        <div className="cf-project-filter-field">
          <label htmlFor="cf-project-team">{message(locale, 'projectTeam')}</label>
          <select id="cf-project-team" value={filters.teamId || ''} onChange={event => updateFilters({ teamId: event.target.value })}>
            <option value="">{message(locale, 'allTeams')}</option>
            {teams.map(team => (
              <option key={team.id} value={team.id}>
                {team.name}
              </option>
            ))}
          </select>
        </div>
        <div className="cf-project-filter-field">
          <label htmlFor="cf-project-category">{message(locale, 'projectCategory')}</label>
          <select
            id="cf-project-category"
            value={filters.categoryId || ''}
            onChange={event => updateFilters({ categoryId: event.target.value })}
          >
            <option value="">{message(locale, 'allCategories')}</option>
            {categories.map(category => (
              <option key={category.id} value={category.id}>
                {category[`name${locale === 'kk' ? 'Kk' : locale === 'ru' ? 'Ru' : 'En'}`]}
              </option>
            ))}
          </select>
        </div>
        <div className="cf-project-filter-field">
          <label htmlFor="cf-project-status">{message(locale, 'projectStatus')}</label>
          <select id="cf-project-status" value={filters.status || ''} onChange={event => updateFilters({ status: event.target.value })}>
            <option value="">{message(locale, 'allStatuses')}</option>
            {statuses.map(status => (
              <option key={status} value={status}>
                {statusName(status)}
              </option>
            ))}
          </select>
        </div>
        {hasFilters && (
          <button type="button" className="cf-link-button" onClick={resetFilters}>
            {message(locale, 'clearFilters')}
          </button>
        )}
      </form>
      <RequestState state={visibleState} retry={() => setLoadGeneration(value => value + 1)} />
      {visibleState === 'ready' &&
        (pageData.content.length ? (
          <>
            <p className="cf-project-count">
              {message(locale, 'projectCountLabel')}: {pageData.totalElements}
            </p>
            <div className="cf-project-rows">
              {pageData.content.map((item, index) => (
                <Link className="cf-project-row" key={item.id} to={`/projects/${item.id}/overview`}>
                  <span className="cf-project-number" aria-hidden="true">
                    {String(pageData.page * pageData.size + index + 1).padStart(2, '0')}
                  </span>
                  <span className="cf-project-main">
                    <strong>{item.title}</strong>
                    <small>{item.teamName}</small>
                  </span>
                  <span className="cf-project-status">{statusName(item.status)}</span>
                  <time dateTime={item.deadline}>{formatLocalDate(item.deadline, locale)}</time>
                </Link>
              ))}
            </div>
            <nav className="cf-project-pager" aria-label={message(locale, 'pages')}>
              <button type="button" disabled={pageData.page <= 0} onClick={() => setPage(pageData.page - 1)}>
                {message(locale, 'previous')}
              </button>
              <span>
                {message(locale, 'page')} {pageData.page + 1} {message(locale, 'of')} {Math.max(1, pageData.totalPages)}
              </span>
              <button type="button" disabled={pageData.page + 1 >= pageData.totalPages} onClick={() => setPage(pageData.page + 1)}>
                {message(locale, 'next')}
              </button>
            </nav>
          </>
        ) : (
          <p className="cf-project-empty">{message(locale, hasFilters ? 'noProjectResults' : 'noProjects')}</p>
        ))}
    </section>
  );
};
