import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { AccountDTO, Locale, MembershipRequestDTO, TeamDTO, TeamMemberDTO, TeamDraft } from 'app/shared/api/campusflow';
import { getAuthSessionEpoch, getAuthSessionIdentity } from 'app/shared/reducers/auth-session';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { draftState } from '../shared/draft-state';
import { teamApi } from './team-api';
import { TeamLeadershipTransfer } from './team-leadership-transfer';
import { useTeamSession } from './team-session';
import './teams.scss';

const apiProblemCode = (error: unknown): string | undefined => {
  if (!error || typeof error !== 'object') return undefined;
  const response = (error as { response?: { data?: { code?: unknown } } }).response;
  return typeof response?.data?.code === 'string' ? response.data.code : undefined;
};

const isReadyTeam = (state: State, team?: TeamDTO): team is TeamDTO => state === 'ready' && !!team;

type TeamMemberRosterProps = {
  members: TeamMemberDTO[];
  accountId?: number;
  accountRole?: AccountDTO['role'];
  leader: boolean;
  closedAt?: string;
  locale: Locale;
  membershipConfirm?: { userId: number; name: string; self: boolean };
  busy: boolean;
  blocked: boolean;
  membershipNeedsReconcile: boolean;
  onBegin: (member: TeamMemberDTO) => void;
  onConfirm: (member: TeamMemberDTO) => void;
  onCancel: () => void;
};

const TeamMemberRoster = ({
  members,
  accountId,
  accountRole,
  leader,
  closedAt,
  locale,
  membershipConfirm,
  busy,
  blocked,
  membershipNeedsReconcile,
  onBegin,
  onConfirm,
  onCancel,
}: TeamMemberRosterProps) => (
  <section className="cf-team-section">
    <h2>{message(locale, 'members')}</h2>
    <ol className="cf-team-members">
      {members.map(item => {
        const self = item.user.id === accountId;
        const mayLeave = accountRole === 'STUDENT' && !leader && self && item.role === 'MEMBER' && !closedAt;
        const mayRemove = accountRole === 'STUDENT' && leader && !self && item.role === 'MEMBER' && !closedAt;
        const confirm = membershipConfirm?.userId === item.user.id ? membershipConfirm : undefined;
        return (
          <li key={item.id}>
            {item.user.firstName} {item.user.lastName} <span>{message(locale, item.role === 'LEADER' ? 'leader' : 'member')}</span>
            {(mayLeave || mayRemove) && (
              <div className="cf-team-membership-actions">
                <button type="button" disabled={busy || blocked || membershipNeedsReconcile} onClick={() => onBegin(item)}>
                  {message(locale, mayLeave ? 'teamMemberLeave' : 'teamMemberRemove')}
                </button>
                {confirm && (
                  <div className="cf-membership-confirmation" role="group" aria-label={message(locale, 'teamMemberConfirmAction')}>
                    <p>{message(locale, 'teamMemberConfirm').replace('{name}', confirm.name)}</p>
                    <button type="button" disabled={busy || blocked || membershipNeedsReconcile} onClick={() => onConfirm(item)}>
                      {message(locale, 'teamMemberConfirmAction')}
                    </button>
                    <button type="button" disabled={busy} onClick={onCancel}>
                      {message(locale, 'cancel')}
                    </button>
                  </div>
                )}
              </div>
            )}
          </li>
        );
      })}
    </ol>
  </section>
);

type TeamRequestsProps = {
  requests: MembershipRequestDTO[];
  accountId?: number;
  leader: boolean;
  locale: Locale;
  busy: boolean;
  blocked: boolean;
  onDecision: (row: MembershipRequestDTO, decision: 'ACCEPT' | 'REJECT' | 'CANCELLED') => void;
};

const TeamRequests = ({ requests, accountId, leader, locale, busy, blocked, onDecision }: TeamRequestsProps) => {
  const visibleRequests = requests.filter(row =>
    leader ? row.kind === 'JOIN_REQUEST' || row.initiator.id === accountId : row.student.id === accountId,
  );
  return (
    <section className="cf-team-section">
      <h2>{message(locale, leader ? 'teamRequests' : 'myRequests')}</h2>
      {visibleRequests.length === 0 ? (
        <p>{message(locale, 'noRequests')}</p>
      ) : (
        visibleRequests.map(row => (
          <div className="cf-team-row" key={row.id}>
            <span>
              {row.student.firstName} {row.student.lastName}
            </span>
            <span>{message(locale, row.kind === 'JOIN_REQUEST' ? 'joinRequest' : 'invitationPending')}</span>
            <div>
              {row.kind === 'JOIN_REQUEST' && leader && (
                <>
                  <button type="button" disabled={busy || blocked} onClick={() => onDecision(row, 'ACCEPT')}>
                    {message(locale, 'accept')}
                  </button>
                  <button type="button" disabled={busy || blocked} onClick={() => onDecision(row, 'REJECT')}>
                    {message(locale, 'reject')}
                  </button>
                </>
              )}
              {row.initiator.id === accountId && (
                <button type="button" disabled={busy || blocked} onClick={() => onDecision(row, 'CANCELLED')}>
                  {message(locale, 'cancelRequest')}
                </button>
              )}
            </div>
          </div>
        ))
      )}
    </section>
  );
};

export const TeamDetail = () => {
  const { id: rawId } = useParams();
  const id = Number(rawId);
  const account = useAppSelector(s => s.authentication.account);
  const accountId = account.id;
  const accountRole = account.role;
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const identity = getAuthSessionIdentity();
  const sessionKey = `${identity.epoch}:${identity.token || ''}:${getAuthSessionEpoch()}`;
  const session = useTeamSession(accountId, id);
  const [team, setTeam] = useState<TeamDTO>();
  const [members, setMembers] = useState<TeamMemberDTO[]>([]);
  const [requests, setRequests] = useState<MembershipRequestDTO[]>([]);
  const [status, setStatus] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [actionState, setActionState] = useState<State>('ready');
  const [draft, setDraft] = useState<TeamDraft>({ name: '', description: '' });
  const [draftOwner, setDraftOwner] = useState(accountId);
  const [editing, setEditing] = useState(false);
  const [inviteId, setInviteId] = useState('');
  const [uncertain, setUncertain] = useState<{
    kind: 'update' | 'invite' | 'request' | 'membership';
    wanted?: TeamDraft;
    requestId?: number;
    decision?: string;
    userId?: number;
    knownIds?: number[];
    self?: boolean;
  }>();
  const [membershipConfirm, setMembershipConfirm] = useState<{ userId: number; name: string; self: boolean }>();
  const [membershipMessageKey, setMembershipMessageKey] = useState<MessageKey>();
  const [membershipNeedsReconcile, setMembershipNeedsReconcile] = useState(false);
  const [membershipEnded, setMembershipEnded] = useState(false);
  const busyRef = useRef(false);
  const firstLoadRef = useRef(true);
  const viewKeyRef = useRef('');
  const visibleDraft = draftOwner === accountId ? draft : { name: '', description: '' };
  const visibleInviteId = draftOwner === accountId ? inviteId : '';
  const detailKey = String(id);
  const viewKey = `${accountId}:${accountRole}:${detailKey}:${sessionKey}`;
  viewKeyRef.current = viewKey;
  const hideTeam = membershipEnded || (uncertain?.kind === 'membership' && uncertain.self === true);
  const visibleStatus: State = hideTeam ? (membershipEnded ? 'ready' : 'unknown') : loadedKey === viewKey ? status : 'loading';
  const visibleTeam = !hideTeam && loadedKey === viewKey ? team : undefined;
  const leader = visibleTeam?.leaderId === accountId;
  const authContextRef = useRef({ accountId, accountRole, sessionKey });
  const saveEditDraft = (next: TeamDraft) => {
    setDraft(next);
    setDraftOwner(accountId);
    if (accountId) draftState.set(accountId, 'team-edit', detailKey, { ...next, editing: true });
  };
  const saveInviteDraft = (next: string) => {
    setInviteId(next);
    setDraftOwner(accountId);
    if (accountId) draftState.set(accountId, 'team-invite', detailKey, { userId: next });
  };
  useEffect(() => {
    const previous = authContextRef.current;
    const changed = previous.accountId !== accountId || previous.accountRole !== accountRole || previous.sessionKey !== sessionKey;
    authContextRef.current = { accountId, accountRole, sessionKey };
    if (!changed) return;
    for (const owner of new Set([previous.accountId, accountId])) {
      if (owner) {
        draftState.delete(owner, 'team-edit', detailKey);
        draftState.delete(owner, 'team-invite', detailKey);
      }
    }
    busyRef.current = false;
    firstLoadRef.current = true;
    setDraft({ name: '', description: '' });
    setDraftOwner(accountId);
    setEditing(false);
    setInviteId('');
    setUncertain(undefined);
    setMembershipConfirm(undefined);
    setMembershipMessageKey(undefined);
    setMembershipNeedsReconcile(false);
    setMembershipEnded(false);
    setActionState('ready');
  }, [accountId, accountRole, sessionKey, detailKey]);
  const load = useCallback(async () => {
    if (membershipEnded) return;
    if (!Number.isSafeInteger(id) || id < 1) {
      setStatus('denied');
      return;
    }
    const current = session.capture();
    setStatus('loading');
    try {
      const [nextTeam, nextMembers, nextRequests] = await Promise.all([teamApi.detail(id), teamApi.members(id), teamApi.requests(id)]);
      if (!current()) return;
      setTeam(nextTeam);
      setMembers(nextMembers);
      setRequests(nextRequests);
      setLoadedKey(viewKey);
      setStatus('ready');
      if (firstLoadRef.current) {
        setDraft({ name: nextTeam.name, description: nextTeam.description });
        firstLoadRef.current = false;
      }
    } catch (error) {
      if (current()) {
        setTeam(undefined);
        setLoadedKey(viewKey);
        setStatus(requestState(error));
      }
    }
  }, [id, accountId, membershipEnded, viewKey]);
  useEffect(() => {
    firstLoadRef.current = true;
    busyRef.current = false;
    if (!accountId) return;
    const savedEdit = draftState.get(accountId, 'team-edit', detailKey) as (TeamDraft & { editing?: boolean }) | undefined;
    const savedInvite = draftState.get(accountId, 'team-invite', detailKey) as { userId: string } | undefined;
    if (savedEdit) {
      setDraft({ name: savedEdit.name, description: savedEdit.description });
      setEditing(savedEdit.editing === true);
      firstLoadRef.current = false;
    } else {
      setEditing(false);
    }
    setInviteId(savedInvite?.userId || '');
    setDraftOwner(accountId);
    setUncertain(undefined);
    setMembershipConfirm(undefined);
    setMembershipMessageKey(undefined);
    setMembershipNeedsReconcile(false);
    setMembershipEnded(false);
    setActionState('ready');
  }, [id, accountId]);
  useEffect(() => {
    void load();
  }, [load, locale]);
  const finishTeamLeave = () => {
    setMembershipEnded(true);
    setTeam(undefined);
    setMembers([]);
    setRequests([]);
    setLoadedKey(viewKey);
    setStatus('ready');
    setUncertain(undefined);
    setMembershipConfirm(undefined);
    setMembershipNeedsReconcile(false);
    setMembershipMessageKey('teamMemberLeft');
    setActionState('ready');
  };
  const reconcile = async (operation = uncertain) => {
    if (!operation) return;
    const current = session.current();
    try {
      if (operation.kind === 'membership' && operation.self) {
        const currentTeams = await teamApi.myTeams();
        if (!current()) return;
        if (!currentTeams.some(currentTeam => currentTeam.id === id)) {
          finishTeamLeave();
          return;
        }
      }
      const [freshTeam, freshMembers, history] = await Promise.all([teamApi.detail(id), teamApi.members(id), teamApi.requestHistory(id)]);
      if (!current()) return;
      setTeam(freshTeam);
      setMembers(freshMembers);
      setRequests(history.filter(row => row.status === 'PENDING'));
      setStatus('ready');
      if (operation.kind === 'membership') {
        const stillActive = freshMembers.some(member => member.user.id === operation.userId);
        setUncertain(undefined);
        setMembershipConfirm(undefined);
        setMembershipNeedsReconcile(false);
        setActionState('ready');
        if (stillActive) setMembershipMessageKey('teamMembershipUnchanged');
        else if (operation.self) finishTeamLeave();
        else setMembershipMessageKey('teamMemberRemoved');
        return;
      }
      const resolved =
        operation.kind === 'update'
          ? freshTeam.name === operation.wanted?.name && freshTeam.description === operation.wanted.description
          : operation.kind === 'invite'
            ? history.some(row => row.kind === 'INVITATION' && row.student.id === operation.userId && !operation.knownIds?.includes(row.id))
            : history.some(row => row.id === operation.requestId && row.status === operation.decision);
      if (resolved) {
        setUncertain(undefined);
        setActionState('ready');
        if (operation.kind === 'update') setEditing(false);
        if (operation.kind === 'update' && accountId) draftState.delete(accountId, 'team-edit', detailKey);
        if (operation.kind === 'invite') {
          setInviteId('');
          if (accountId) draftState.delete(accountId, 'team-invite', detailKey);
        }
      } else {
        setActionState('unknown');
      }
    } catch {
      if (current()) setActionState('unknown');
    }
  };
  const captureTransferView = () => {
    const current = session.current();
    const capturedViewKey = viewKey;
    return () => current() && viewKeyRef.current === capturedViewKey;
  };
  const refreshTransferSnapshot = async (): Promise<TeamDTO | undefined> => {
    const current = captureTransferView();
    session.invalidateReads();
    setStatus('loading');
    try {
      const [freshTeam, freshMembers, freshRequests] = await Promise.all([teamApi.detail(id), teamApi.members(id), teamApi.requests(id)]);
      if (!current()) return undefined;
      setTeam(freshTeam);
      setMembers(freshMembers);
      setRequests(freshRequests);
      setStatus('ready');
      setLoadedKey(viewKey);
      return freshTeam;
    } catch {
      if (current()) {
        setLoadedKey(viewKey);
        setStatus('unknown');
      }
      return undefined;
    }
  };
  const setTransferBusy = (busy: boolean) => {
    busyRef.current = busy;
    setActionState(busy ? 'loading' : 'ready');
  };
  const update = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!team || busyRef.current || uncertain || team.leaderId !== accountId) return;
    const wanted = { name: visibleDraft.name.trim(), description: visibleDraft.description.trim() };
    if (!wanted.name || !wanted.description || wanted.name.length > 200 || wanted.description.length > 10000) {
      setActionState('error');
      return;
    }
    busyRef.current = true;
    setActionState('loading');
    const current = session.current();
    try {
      const result = await teamApi.update(id, { ...wanted, expectedVersion: team.version });
      if (current()) {
        session.invalidateReads();
        setTeam(result);
        setLoadedKey(viewKey);
        setStatus('ready');
        setDraft(wanted);
        setEditing(false);
        setActionState('ready');
        if (accountId) draftState.delete(accountId, 'team-edit', detailKey);
      }
    } catch (error) {
      if (current()) {
        const next = requestState(error, true);
        setActionState(next);
        if (next === 'unknown') {
          const operation = { kind: 'update' as const, wanted };
          setUncertain(operation);
          await reconcile(operation);
        } else if (next === 'conflict') await load();
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };
  const invite = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!team || team.leaderId !== accountId || busyRef.current || uncertain) return;
    const userId = Number(visibleInviteId);
    if (!Number.isSafeInteger(userId) || userId < 1) {
      setActionState('error');
      return;
    }
    if (requests.some(row => row.kind === 'INVITATION' && row.student.id === userId)) {
      setActionState('conflict');
      return;
    }
    busyRef.current = true;
    setActionState('loading');
    const current = session.current();
    let knownIds: number[];
    try {
      const before = await teamApi.requestHistory(id);
      if (!current()) {
        return;
      }
      knownIds = before.map(row => row.id);
    } catch (error) {
      if (current()) setActionState(requestState(error));
      if (current()) busyRef.current = false;
      return;
    }
    try {
      await teamApi.invite(id, { userId });
      if (current()) {
        setInviteId('');
        setActionState('ready');
        if (accountId) draftState.delete(accountId, 'team-invite', detailKey);
        await load();
      }
    } catch (error) {
      if (current()) {
        const next = requestState(error, true);
        setActionState(next);
        if (next === 'unknown') {
          const operation = { kind: 'invite' as const, userId, knownIds };
          setUncertain(operation);
          await reconcile(operation);
        } else if (next === 'conflict') await load();
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };
  const decide = async (row: MembershipRequestDTO, decision: 'ACCEPT' | 'REJECT' | 'CANCELLED') => {
    if (busyRef.current || uncertain) return;
    busyRef.current = true;
    setActionState('loading');
    const current = session.current();
    try {
      if (decision === 'CANCELLED') await teamApi.cancel(row.id, row.version);
      else await teamApi.decide(row.id, { decision, expectedVersion: row.version });
      if (current()) {
        setActionState('ready');
        await load();
      }
    } catch (error) {
      if (current()) {
        const next = requestState(error, true);
        setActionState(next);
        if (next === 'unknown') {
          const operation = {
            kind: 'request' as const,
            requestId: row.id,
            decision: decision === 'ACCEPT' ? 'ACCEPTED' : decision === 'REJECT' ? 'REJECTED' : 'CANCELLED',
          };
          setUncertain(operation);
          await reconcile(operation);
        } else if (next === 'conflict') await load();
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };
  const beginMembershipChange = (member: TeamMemberDTO) => {
    if (!visibleTeam || member.role !== 'MEMBER' || membershipEnded || membershipNeedsReconcile || uncertain || actionState === 'loading')
      return;
    const self = member.user.id === accountId;
    if (!self && !leader) return;
    setMembershipMessageKey(undefined);
    setMembershipConfirm({
      userId: member.user.id,
      name: `${member.user.firstName} ${member.user.lastName}`.trim(),
      self,
    });
  };
  const confirmMembershipChange = async (member: TeamMemberDTO) => {
    if (!visibleTeam || member.role !== 'MEMBER' || busyRef.current || uncertain || membershipEnded || membershipNeedsReconcile) return;
    const self = member.user.id === accountId;
    if (!self && !leader) return;
    busyRef.current = true;
    setActionState('loading');
    setMembershipConfirm(undefined);
    setMembershipMessageKey(undefined);
    const current = session.current();
    try {
      await teamApi.removeMember(id, member.user.id, visibleTeam.version);
      if (!current()) return;
      setUncertain(undefined);
      setMembershipNeedsReconcile(false);
      if (self) {
        finishTeamLeave();
      } else {
        setMembershipMessageKey('teamMemberRemoved');
        setActionState('ready');
        await load();
      }
    } catch (error) {
      if (!current()) return;
      const code = apiProblemCode(error);
      if (code === 'membership.assignedTasks') {
        setActionState('ready');
        setMembershipNeedsReconcile(true);
        setMembershipMessageKey('teamMembershipAssignedTasks');
      } else if (code === 'membership.transferRequired') {
        setActionState('ready');
        setMembershipNeedsReconcile(true);
        setMembershipMessageKey('teamLeaderTransferRequired');
      } else if (code === 'state.conflict') {
        setActionState('ready');
        setMembershipNeedsReconcile(true);
        setMembershipMessageKey('teamMembershipBlocked');
      } else if (code === 'version.conflict') {
        setActionState('ready');
        setMembershipNeedsReconcile(true);
        setMembershipMessageKey('teamMembershipConflict');
      } else {
        const next = requestState(error, true);
        setActionState(next);
        setMembershipMessageKey(next === 'unknown' ? 'teamMembershipUnknown' : 'teamMembershipError');
        if (next === 'unknown') {
          const operation = { kind: 'membership' as const, userId: member.user.id, self };
          setUncertain(operation);
          await reconcile(operation);
        }
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };
  const refreshMembership = async () => {
    if (!membershipNeedsReconcile || busyRef.current) return;
    setMembershipConfirm(undefined);
    setActionState('loading');
    const current = session.capture();
    try {
      const [freshTeam, freshMembers, freshRequests] = await Promise.all([teamApi.detail(id), teamApi.members(id), teamApi.requests(id)]);
      if (!current()) return;
      setTeam(freshTeam);
      setMembers(freshMembers);
      setRequests(freshRequests);
      setLoadedKey(viewKey);
      setStatus('ready');
      setMembershipNeedsReconcile(false);
      setActionState('ready');
    } catch (error) {
      if (!current()) return;
      const next = requestState(error);
      setTeam(undefined);
      setMembers([]);
      setRequests([]);
      setLoadedKey(viewKey);
      setStatus(next);
      setMembershipNeedsReconcile(true);
      setActionState(next);
    }
  };
  if (!Number.isSafeInteger(id) || id < 1)
    return (
      <section className="cf-page cf-teams">
        <RequestState state="denied" />
      </section>
    );
  return (
    <section className="cf-page cf-teams">
      <header className="cf-teams-head cf-team-detail-head">
        <h1>
          <CfIcon name="users" size={28} />
          {visibleTeam?.name || message(locale, 'team')}
        </h1>
        <Link to="/teams">{message(locale, 'myTeams')}</Link>
      </header>
      <RequestState state={visibleStatus} retry={uncertain ? () => void reconcile() : visibleStatus === 'unknown' ? undefined : load} />
      <TeamLeadershipTransfer
        key={viewKey}
        team={visibleTeam}
        members={members}
        accountId={accountId}
        accountRole={accountRole}
        viewKey={viewKey}
        actionsReady={visibleStatus === 'ready'}
        disabled={actionState === 'loading' || !!uncertain || membershipNeedsReconcile}
        captureCurrentView={captureTransferView}
        refreshSnapshot={refreshTransferSnapshot}
        onBusyChange={setTransferBusy}
      />
      {membershipEnded && (
        <div className="cf-membership-ended">
          <p role="status">{message(locale, 'teamMemberLeft')}</p>
          <Link to="/teams">{message(locale, 'myTeams')}</Link>
        </div>
      )}
      {hideTeam && !membershipEnded && membershipMessageKey && <p role="alert">{message(locale, membershipMessageKey)}</p>}
      {isReadyTeam(visibleStatus, visibleTeam) && (
        <>
          <p className="cf-team-description">{visibleTeam.description}</p>
          <p>
            <Link to={`/projects?teamId=${visibleTeam.id}`}>{message(locale, 'projects')}</Link>
          </p>
          <p>
            {message(locale, 'leader')}: {members.find(item => item.role === 'LEADER')?.user.firstName}{' '}
            {members.find(item => item.role === 'LEADER')?.user.lastName}
          </p>
          <TeamMemberRoster
            members={members}
            accountId={accountId}
            accountRole={accountRole}
            leader={leader}
            closedAt={visibleTeam.closedAt}
            locale={locale}
            membershipConfirm={membershipConfirm}
            busy={actionState === 'loading'}
            blocked={!!uncertain}
            membershipNeedsReconcile={membershipNeedsReconcile}
            onBegin={beginMembershipChange}
            onConfirm={member => void confirmMembershipChange(member)}
            onCancel={() => setMembershipConfirm(undefined)}
          />
          {leader && <p role="status">{message(locale, 'teamLeaderTransferRequired')}</p>}
          {leader && (
            <>
              <section className="cf-team-section">
                <h2>{message(locale, 'editTeam')}</h2>
                {!editing ? (
                  <button
                    type="button"
                    onClick={() => {
                      setEditing(true);
                      saveEditDraft(visibleDraft);
                    }}
                  >
                    {message(locale, 'edit')}
                  </button>
                ) : (
                  <form onSubmit={update}>
                    <label htmlFor="cf-team-name">{message(locale, 'teamName')}</label>
                    <input
                      id="cf-team-name"
                      required
                      maxLength={200}
                      value={visibleDraft.name}
                      onChange={e => saveEditDraft({ ...visibleDraft, name: e.target.value })}
                    />
                    <label htmlFor="cf-team-description">{message(locale, 'description')}</label>
                    <textarea
                      id="cf-team-description"
                      required
                      maxLength={10000}
                      value={visibleDraft.description}
                      onChange={e => saveEditDraft({ ...visibleDraft, description: e.target.value })}
                    />
                    <div>
                      <button type="submit" disabled={busyRef.current || !!uncertain}>
                        {message(locale, 'save')}
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setEditing(false);
                          setDraft({ name: visibleTeam.name, description: visibleTeam.description });
                          if (accountId) draftState.delete(accountId, 'team-edit', detailKey);
                        }}
                      >
                        {message(locale, 'cancel')}
                      </button>
                    </div>
                  </form>
                )}
              </section>
              <section className="cf-team-section">
                <h2>{message(locale, 'inviteStudent')}</h2>
                <form onSubmit={invite}>
                  <label htmlFor="cf-invite-id">{message(locale, 'studentId')}</label>
                  <input
                    id="cf-invite-id"
                    inputMode="numeric"
                    pattern="[0-9]+"
                    required
                    value={visibleInviteId}
                    onChange={e => saveInviteDraft(e.target.value)}
                  />
                  <button type="submit" disabled={busyRef.current || !!uncertain}>
                    {message(locale, 'sendInvitation')}
                  </button>
                </form>
              </section>
            </>
          )}
          <TeamRequests
            requests={requests}
            accountId={accountId}
            leader={leader}
            locale={locale}
            busy={busyRef.current}
            blocked={!!uncertain}
            onDecision={(row, decision) => void decide(row, decision)}
          />
        </>
      )}
      {membershipMessageKey && !membershipEnded && !hideTeam && (
        <p role={['teamMemberLeft', 'teamMemberRemoved', 'teamMembershipUnchanged'].includes(membershipMessageKey) ? 'status' : 'alert'}>
          {message(locale, membershipMessageKey)}
        </p>
      )}
      {membershipNeedsReconcile && !membershipEnded && (
        <button type="button" className="cf-link-button" disabled={actionState === 'loading'} onClick={() => void refreshMembership()}>
          {message(locale, 'teamMembershipReconcile')}
        </button>
      )}
      <RequestState state={actionState} retry={uncertain ? () => reconcile() : undefined} />
    </section>
  );
};
export default TeamDetail;
