import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, MembershipRequestDTO, PageTeamCardDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatNumber, message } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from './team-api';
import { useTeamSession } from './team-session';
import './teams.scss';

export const TeamCatalog = () => {
  const accountId = useAppSelector(s => s.authentication.account.id);
  const preferredLocale = useAppSelector(s => s.authentication.account.preferredLocale);
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId);
  const [searchInput, setSearchInput] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [data, setData] = useState<PageTeamCardDTO>();
  const [requests, setRequests] = useState<MembershipRequestDTO[]>([]);
  const [myTeamIds, setMyTeamIds] = useState<number[]>([]);
  const [status, setStatus] = useState<State>('loading');
  const [loadedOwner, setLoadedOwner] = useState<number>();
  const [writeState, setWriteState] = useState<State>('ready');
  type Operation = { teamId: number; kind: 'join' | 'cancel'; requestId?: number; knownIds?: number[] };
  const [uncertain, setUncertain] = useState<Operation>();
  const busyRef = useRef(false);
  const visibleStatus: State = loadedOwner === accountId ? status : 'loading';
  const load = useCallback(async () => {
    const current = session.capture();
    setStatus('loading');
    try {
      const [next, pending, mine] = await Promise.all([teamApi.catalog(page, search), teamApi.requests(), teamApi.myTeams()]);
      if (!current()) return;
      setData(next);
      setRequests(pending);
      setMyTeamIds(mine.map(item => item.id));
      setLoadedOwner(accountId);
      setStatus(next.content.length ? 'ready' : 'empty');
    } catch (error) {
      if (current()) {
        setData(undefined);
        setLoadedOwner(accountId);
        setStatus(requestState(error));
      }
    }
  }, [page, search, accountId]);
  useEffect(() => {
    void load();
  }, [load, locale, preferredLocale]);
  const reconcile = async (operation: Operation, conflict = false) => {
    const current = session.current();
    try {
      const [history, mine] = await Promise.all([teamApi.requestHistory(), teamApi.myTeams()]);
      if (!current()) return;
      setRequests(history.filter(row => row.status === 'PENDING'));
      const joined = history.find(
        row =>
          row.teamId === operation.teamId &&
          row.student.id === accountId &&
          row.kind === 'JOIN_REQUEST' &&
          !operation.knownIds?.includes(row.id),
      );
      const cancelled = history.find(row => row.id === operation.requestId);
      const memberIds = mine.map(item => item.id);
      setMyTeamIds(joined?.status === 'ACCEPTED' && !memberIds.includes(operation.teamId) ? [...memberIds, operation.teamId] : memberIds);
      if (operation.kind === 'join' && joined) {
        setUncertain(undefined);
        setWriteState(joined.status === 'PENDING' || joined.status === 'ACCEPTED' ? 'ready' : 'conflict');
      } else if (operation.kind === 'cancel' && cancelled?.status === 'CANCELLED') {
        setUncertain(undefined);
        setWriteState('ready');
      } else if (conflict && (operation.kind === 'join' || cancelled)) {
        setUncertain(undefined);
        setWriteState('conflict');
      } else {
        setUncertain(operation);
        setWriteState('unknown');
      }
    } catch {
      if (current()) {
        setUncertain(operation);
        setWriteState('unknown');
      }
    }
  };
  const join = async (id: number) => {
    if (busyRef.current || uncertain || myTeamIds.includes(id) || requests.some(row => row.teamId === id && row.student.id === accountId))
      return;
    busyRef.current = true;
    setWriteState('loading');
    const current = session.current();
    let knownIds: number[];
    try {
      const before = await teamApi.requestHistory();
      if (!current()) {
        busyRef.current = false;
        return;
      }
      knownIds = before.map(row => row.id);
    } catch (error) {
      if (current()) setWriteState(requestState(error));
      busyRef.current = false;
      return;
    }
    try {
      const created = await teamApi.join(id);
      if (current()) {
        setRequests(previous => [...previous, created]);
        setWriteState('ready');
      }
    } catch (error) {
      if (current()) {
        const next = requestState(error, true);
        setWriteState(next);
        if (next === 'unknown') {
          const operation = { teamId: id, kind: 'join' as const, knownIds };
          setUncertain(operation);
          await reconcile(operation);
        } else if (next === 'conflict') await reconcile({ teamId: id, kind: 'join', knownIds }, true);
      }
    } finally {
      busyRef.current = false;
    }
  };
  const cancel = async (row: MembershipRequestDTO) => {
    if (busyRef.current || uncertain) return;
    busyRef.current = true;
    setWriteState('loading');
    const current = session.current();
    try {
      await teamApi.cancel(row.id, row.version);
      if (current()) {
        setRequests(previous => previous.filter(item => item.id !== row.id));
        setWriteState('ready');
      }
    } catch (error) {
      if (current()) {
        const next = requestState(error, true);
        setWriteState(next);
        if (next === 'unknown') {
          const operation = { teamId: row.teamId, kind: 'cancel' as const, requestId: row.id };
          setUncertain(operation);
          await reconcile(operation);
        } else if (next === 'conflict') await reconcile({ teamId: row.teamId, kind: 'cancel', requestId: row.id }, true);
      }
    } finally {
      busyRef.current = false;
    }
  };
  return (
    <section className="cf-page cf-teams">
      <header className="cf-teams-head">
        <h1>
          <CfIcon name="search" size={28} />
          {message(locale, 'findTeam')}
        </h1>
        <Link to="/teams">{message(locale, 'myTeams')}</Link>
      </header>
      <form
        className="cf-team-search"
        onSubmit={event => {
          event.preventDefault();
          setPage(0);
          setSearch(searchInput.trim());
        }}
      >
        <label htmlFor="cf-team-search">{message(locale, 'searchTeams')}</label>
        <div>
          <input id="cf-team-search" value={searchInput} onChange={event => setSearchInput(event.target.value)} />
          <button type="submit">{message(locale, 'search')}</button>
        </div>
      </form>
      <RequestState state={visibleStatus} retry={load} emptyMessage="noSearchTeams" />
      {visibleStatus === 'ready' &&
        data?.content.map((card, index) => {
          const pending = requests.find(row => row.teamId === card.teamId && row.student.id === accountId);
          return (
            <article className="cf-team-card" key={card.teamId}>
              <div className="cf-team-card-head">
                <span className="cf-team-index">{String(page * 20 + index + 1).padStart(2, '0')}</span>
                <h2>{card.name}</h2>
                <span>{message(locale, card.teamActivity === 'ACTIVE' ? 'teamActive' : 'teamCompleted')}</span>
              </div>
              <dl>
                <div>
                  <dt>{message(locale, 'members')}</dt>
                  <dd>
                    {formatNumber(card.memberCount, locale)} · {card.memberNames.join(', ') || '—'}
                  </dd>
                </div>
                <div>
                  <dt>{message(locale, 'categories')}</dt>
                  <dd>{card.categoryNames.join(', ') || '—'}</dd>
                </div>
                <div>
                  <dt>{message(locale, 'mentors')}</dt>
                  <dd>{card.mentorNames.join(', ') || '—'}</dd>
                </div>
              </dl>
              {myTeamIds.includes(card.teamId) ? (
                <span>{message(locale, 'alreadyMember')}</span>
              ) : pending ? (
                <div className="cf-team-action">
                  <span>{message(locale, 'pendingRequest')}</span>
                  {pending.kind === 'JOIN_REQUEST' && (
                    <button type="button" disabled={busyRef.current || !!uncertain} onClick={() => cancel(pending)}>
                      {message(locale, 'cancelRequest')}
                    </button>
                  )}
                </div>
              ) : (
                <button type="button" disabled={busyRef.current || !!uncertain} onClick={() => join(card.teamId)}>
                  {message(locale, 'requestJoin')}
                </button>
              )}
            </article>
          );
        })}
      {visibleStatus === 'ready' && data && data.totalPages > 1 && (
        <nav className="cf-team-pager" aria-label={message(locale, 'pages')}>
          <button type="button" disabled={page === 0 || status === 'loading'} onClick={() => setPage(page - 1)}>
            {message(locale, 'previous')}
          </button>
          <span>
            {message(locale, 'page')} {page + 1} {message(locale, 'of')} {data.totalPages}
          </span>
          <button type="button" disabled={page >= data.totalPages - 1 || status === 'loading'} onClick={() => setPage(page + 1)}>
            {message(locale, 'next')}
          </button>
        </nav>
      )}
      <RequestState state={writeState} retry={uncertain ? () => reconcile(uncertain) : writeState === 'conflict' ? load : undefined} />
    </section>
  );
};
export default TeamCatalog;
