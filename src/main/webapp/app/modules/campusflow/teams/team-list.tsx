import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, MembershipRequestDTO, TeamDTO, TeamDraft } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { message } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { draftState } from '../shared/draft-state';
import { teamApi } from './team-api';
import { useTeamSession } from './team-session';
import './teams.scss';

export const TeamList = () => {
  const navigate = useNavigate();
  const accountId = useAppSelector(s => s.authentication.account.id);
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId);
  const [teams, setTeams] = useState<TeamDTO[]>([]);
  const [requests, setRequests] = useState<MembershipRequestDTO[]>([]);
  const [status, setStatus] = useState<State>('loading');
  const [loadedOwner, setLoadedOwner] = useState<number>();
  const [writeState, setWriteState] = useState<State>('ready');
  const [draft, setDraft] = useState<TeamDraft>({ name: '', description: '' });
  const [draftOwner, setDraftOwner] = useState(accountId);
  const [pendingCreate, setPendingCreate] = useState(false);
  const busyRef = useRef(false);
  const visibleDraft = draftOwner === accountId ? draft : { name: '', description: '' };
  const visibleStatus: State = loadedOwner === accountId ? status : 'loading';
  useEffect(() => {
    if (!accountId) return;
    setDraft((draftState.get(accountId, 'team-create', 'new') as TeamDraft | undefined) || { name: '', description: '' });
    setDraftOwner(accountId);
    setPendingCreate(false);
    setWriteState('ready');
  }, [accountId]);
  const changeDraft = (next: TeamDraft) => {
    setDraft(next);
    setDraftOwner(accountId);
    if (accountId) draftState.set(accountId, 'team-create', 'new', next);
  };
  const load = useCallback(async () => {
    const current = session.capture();
    setStatus('loading');
    try {
      const [nextTeams, nextRequests] = await Promise.all([teamApi.myTeams(), teamApi.requests()]);
      if (!current()) return;
      setTeams(nextTeams);
      setRequests(nextRequests);
      setLoadedOwner(accountId);
      setStatus('ready');
    } catch (error) {
      if (current()) {
        setLoadedOwner(accountId);
        setStatus(requestState(error));
      }
    }
  }, [accountId]);
  useEffect(() => {
    void load();
  }, [load, locale]);
  const reconcileCreate = async () => {
    const current = session.current();
    try {
      const next = await teamApi.myTeams();
      if (!current()) return;
      setTeams(next);
      setWriteState('unknown');
    } catch {
      if (current()) setWriteState('unknown');
    }
  };
  const create = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busyRef.current || pendingCreate) return;
    const wanted = { name: visibleDraft.name.trim(), description: visibleDraft.description.trim() };
    if (!wanted.name || !wanted.description || wanted.name.length > 200 || wanted.description.length > 10000) {
      setWriteState('error');
      return;
    }
    busyRef.current = true;
    setWriteState('loading');
    const current = session.current();
    try {
      await teamApi.myTeams();
      if (!current()) return;
    } catch (error) {
      if (current()) setWriteState(requestState(error));
      busyRef.current = false;
      return;
    }
    try {
      const created = await teamApi.create(wanted);
      if (current()) {
        setDraft({ name: '', description: '' });
        if (accountId) draftState.delete(accountId, 'team-create', 'new');
        setWriteState('ready');
        navigate(`/teams/${created.id}`);
      }
    } catch (error) {
      if (!current()) return;
      const state = requestState(error, true);
      if (state === 'unknown') {
        setPendingCreate(true);
        await reconcileCreate();
      } else setWriteState(state);
    } finally {
      busyRef.current = false;
    }
  };
  const invitations = requests.filter(item => item.kind === 'INVITATION' && item.student.id === accountId);
  return (
    <section className="cf-page cf-teams">
      <header className="cf-teams-head">
        <h1>
          <CfIcon name="users" size={28} />
          {message(locale, 'myTeams')}
        </h1>
        <Link to="/teams/find">{message(locale, 'findTeam')}</Link>
      </header>
      <RequestState state={visibleStatus} retry={load} />
      {visibleStatus === 'ready' && (
        <div className="cf-team-rows">
          {teams.length ? (
            teams.map((team, index) => (
              <Link className="cf-team-row" to={`/teams/${team.id}`} key={team.id}>
                <span className="cf-team-index">{String(index + 1).padStart(2, '0')}</span>
                <span>{team.name}</span>
                <span>
                  {team.memberCount} {message(locale, 'members')}
                </span>
              </Link>
            ))
          ) : (
            <p>{message(locale, 'noTeams')}</p>
          )}
        </div>
      )}
      {visibleStatus === 'ready' && (
        <section className="cf-team-section">
          <h2>{message(locale, 'invitations')}</h2>
          {invitations.length ? (
            invitations.map(item => <InvitationRow key={item.id} item={item} locale={locale} onChange={load} accountId={accountId} />)
          ) : (
            <p>{message(locale, 'noInvitations')}</p>
          )}
        </section>
      )}
      <section className="cf-team-section">
        <h2>{message(locale, 'createTeam')}</h2>
        <form onSubmit={create}>
          <label htmlFor="cf-team-name">{message(locale, 'teamName')}</label>
          <input
            id="cf-team-name"
            required
            maxLength={200}
            value={visibleDraft.name}
            onChange={e => changeDraft({ ...visibleDraft, name: e.target.value })}
          />
          <label htmlFor="cf-team-description">{message(locale, 'description')}</label>
          <textarea
            id="cf-team-description"
            required
            maxLength={10000}
            value={visibleDraft.description}
            onChange={e => changeDraft({ ...visibleDraft, description: e.target.value })}
          />
          <button className="cf-primary" type="submit" disabled={writeState === 'loading' || !!pendingCreate}>
            {message(locale, 'createTeam')}
          </button>
        </form>
        <RequestState state={writeState} retry={pendingCreate ? reconcileCreate : undefined} />
      </section>
    </section>
  );
};

const InvitationRow = ({
  item,
  locale,
  onChange,
  accountId,
}: {
  item: MembershipRequestDTO;
  locale: Locale;
  onChange: () => Promise<void>;
  accountId?: number;
}) => {
  const session = useTeamSession(accountId);
  const [state, setState] = useState<State>('ready');
  const [uncertain, setUncertain] = useState(false);
  const [expectedStatus, setExpectedStatus] = useState<'ACCEPTED' | 'REJECTED'>('ACCEPTED');
  const busyRef = useRef(false);
  const reconcile = async (targetStatus: 'ACCEPTED' | 'REJECTED') => {
    const current = session.current();
    try {
      const latest = await teamApi.requestHistory();
      if (!current()) return;
      if (latest.some(row => row.id === item.id && row.status === targetStatus)) {
        setUncertain(false);
        await onChange();
      } else if (latest.some(row => row.id === item.id && row.status !== 'PENDING')) {
        setUncertain(false);
        setState('conflict');
        await onChange();
      } else {
        setState('unknown');
        setUncertain(true);
      }
    } catch {
      if (current()) setState('unknown');
    }
  };
  const refreshConflict = async () => {
    const current = session.current();
    try {
      const latest = await teamApi.requestHistory();
      if (!current()) return;
      if (latest.some(row => row.id === item.id)) {
        setState('conflict');
        await onChange();
      } else {
        setUncertain(true);
        setState('unknown');
      }
    } catch {
      if (current()) {
        setUncertain(true);
        setState('unknown');
      }
    }
  };
  const decide = async (decision: 'ACCEPT' | 'REJECT') => {
    if (busyRef.current || uncertain) return;
    busyRef.current = true;
    setState('loading');
    const current = session.current();
    try {
      await teamApi.decide(item.id, { decision, expectedVersion: item.version });
      if (current()) await onChange();
    } catch (error) {
      if (current()) {
        const next = requestState(error, true);
        setState(next);
        if (next === 'unknown') {
          setUncertain(true);
          const expected = decision === 'ACCEPT' ? 'ACCEPTED' : 'REJECTED';
          setExpectedStatus(expected);
          await reconcile(expected);
        } else if (next === 'conflict') await refreshConflict();
      }
    } finally {
      busyRef.current = false;
    }
  };
  return (
    <div className="cf-team-row">
      <span>
        {message(locale, 'team')} {item.teamId}
      </span>
      <span>{message(locale, 'invitationPending')}</span>
      <div>
        <button type="button" disabled={busyRef.current || uncertain} onClick={() => decide('ACCEPT')}>
          {message(locale, 'accept')}
        </button>
        <button type="button" disabled={busyRef.current || uncertain} onClick={() => decide('REJECT')}>
          {message(locale, 'reject')}
        </button>
      </div>
      <RequestState state={state} retry={uncertain ? () => reconcile(expectedStatus) : undefined} />
    </div>
  );
};
export default TeamList;
