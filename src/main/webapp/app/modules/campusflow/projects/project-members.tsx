import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type {
  Locale,
  ProjectDTO,
  ProjectMemberDTO,
  ProjectStatus,
  SubmissionMemberDTO,
  TeamMemberDTO,
  UserSummaryDTO,
} from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from '../teams/team-api';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';

const editableStatuses: ProjectStatus[] = ['DRAFT', 'APPROVED', 'IN_PROGRESS'];
const name = (user: UserSummaryDTO) => `${user.firstName} ${user.lastName}`.trim();
const apiProblemCode = (error: unknown): string | undefined => {
  if (!error || typeof error !== 'object') return undefined;
  const response = (error as { response?: { data?: { code?: unknown } } }).response;
  return typeof response?.data?.code === 'string' ? response.data.code : undefined;
};

const membershipWriteFailure = (error: unknown): { state: State; messageKey: MessageKey; needsReconcile: boolean } => {
  switch (apiProblemCode(error)) {
    case 'membership.assignedTasks':
      return { state: 'ready', messageKey: 'projectMembershipAssignedTasks', needsReconcile: false };
    case 'state.conflict':
      return { state: 'ready', messageKey: 'projectMembershipFrozen', needsReconcile: false };
    case 'membership.transferRequired':
      return { state: 'ready', messageKey: 'projectMembershipLeader', needsReconcile: false };
    case 'version.conflict':
      return { state: 'conflict', messageKey: 'projectMembershipConflict', needsReconcile: true };
    default: {
      const state = requestState(error, true);
      if (state === 'unknown') return { state, messageKey: 'projectMembershipUnknown', needsReconcile: true };
      if (state === 'conflict') return { state, messageKey: 'projectMembershipConflict', needsReconcile: true };
      return { state, messageKey: 'projectMembershipError', needsReconcile: false };
    }
  }
};

export const effectiveProjectMembers = (members: ProjectMemberDTO[], teamMembers: TeamMemberDTO[]): UserSummaryDTO[] => {
  const activeIds = new Set(teamMembers.map(member => member.user.id));
  const leader = teamMembers.find(member => member.role === 'LEADER')?.user;
  const byId = new Map<number, UserSummaryDTO>();
  if (leader) byId.set(leader.id, leader);
  members.forEach(member => {
    if (activeIds.has(member.user.id)) byId.set(member.user.id, member.user);
  });
  return [...byId.values()];
};

export const ProjectMembers = ({
  project,
  isLeader,
  teamMembers,
  rosterState,
  onMemberRemoved,
  onChanged,
}: {
  project: ProjectDTO;
  isLeader: boolean;
  teamMembers?: TeamMemberDTO[];
  rosterState: State;
  onMemberRemoved?: () => void;
  onChanged: () => void | Promise<void>;
}) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const accountRole = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const [members, setMembers] = useState<ProjectMemberDTO[]>([]);
  const [history, setHistory] = useState<SubmissionMemberDTO[]>([]);
  const [loadState, setLoadState] = useState<State>('loading');
  const [selectedId, setSelectedId] = useState('');
  const [writeState, setWriteState] = useState<State>('ready');
  const [needsReconcile, setNeedsReconcile] = useState(false);
  const [messageKey, setMessageKey] = useState<
    'projectMemberAdded' | 'projectMemberAlreadyAdded' | 'projectMemberUnknown' | 'projectMemberError' | 'projectMemberReconcileRetry'
  >();
  const [rosterOverride, setRosterOverride] = useState<TeamMemberDTO[]>();
  const [acceptedVersion, setAcceptedVersion] = useState(project.version);
  const [membershipConfirm, setMembershipConfirm] = useState<{ userId: number; name: string; self: boolean }>();
  const [membershipOperation, setMembershipOperation] = useState<{ userId: number; name: string; self: boolean }>();
  const [membershipState, setMembershipState] = useState<State>('ready');
  const [membershipMessageKey, setMembershipMessageKey] = useState<MessageKey>();
  const [membershipNeedsReconcile, setMembershipNeedsReconcile] = useState(false);
  const [membershipEnded, setMembershipEnded] = useState(false);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const busyRef = useRef(false);
  const membershipBusyRef = useRef(false);
  const roster = rosterOverride ?? teamMembers;
  const effective = useMemo(() => (roster ? effectiveProjectMembers(members, roster) : []), [members, roster]);
  const explicitIds = useMemo(() => new Set(members.map(member => member.user.id)), [members]);
  const leaderId = roster?.find(member => member.role === 'LEADER')?.user.id;
  const candidates = useMemo(
    () => (roster ?? []).filter(member => member.user.id !== leaderId && !explicitIds.has(member.user.id)),
    [roster, leaderId, explicitIds],
  );
  const draftScope = String(project.id);

  const loadCurrent = useCallback(
    async (signal?: AbortSignal) => {
      const current = session.current();
      setLoadState('loading');
      try {
        const [nextMembers, nextHistory] = await Promise.all([
          projectApi.members(project.id, signal),
          projectApi.submissionMembers(project.id, signal),
        ]);
        if (!current() || signal?.aborted) return;
        setMembers(nextMembers);
        setHistory(nextHistory);
        setLoadState('ready');
      } catch (error) {
        if (!current() || signal?.aborted) return;
        setLoadState(requestState(error));
      }
    },
    [accountId, project.id],
  );

  useEffect(() => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    void loadCurrent(controller.signal);
    return () => controller.abort();
  }, [loadCurrent]);

  useEffect(() => {
    const saved = accountId
      ? (draftState.get(accountId, 'project-member-add', draftScope) as { userId?: string } | undefined)?.userId
      : undefined;
    setSelectedId(saved ?? '');
    setAcceptedVersion(project.version);
    setNeedsReconcile(false);
    setMessageKey(undefined);
    setWriteState('ready');
    busyRef.current = false;
    setMembershipConfirm(undefined);
    setMembershipOperation(undefined);
    setMembershipState('ready');
    setMembershipMessageKey(undefined);
    setMembershipNeedsReconcile(false);
    setMembershipEnded(false);
    membershipBusyRef.current = false;
  }, [accountId, project.id]);

  useEffect(() => {
    setAcceptedVersion(project.version);
    setNeedsReconcile(false);
  }, [project.version]);

  useEffect(() => {
    setRosterOverride(undefined);
  }, [teamMembers]);

  useEffect(() => () => abortRef.current?.abort(), [accountId, project.id]);

  const updateSelection = (value: string) => {
    setSelectedId(value);
    setMessageKey(undefined);
    if (accountId) {
      if (value) draftState.set(accountId, 'project-member-add', draftScope, { userId: value });
      else draftState.delete(accountId, 'project-member-add', draftScope);
    }
  };

  const reconcile = async () => {
    const current = session.current();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setWriteState('loading');
    try {
      const latest = await projectApi.detail(project.id, controller.signal);
      if (!current() || controller.signal.aborted) return;
      const [nextMembers, nextHistory, nextRoster] = await Promise.all([
        projectApi.members(project.id, controller.signal),
        projectApi.submissionMembers(project.id, controller.signal),
        teamApi.members(latest.teamId),
      ]);
      if (!current() || controller.signal.aborted) return;
      setMembers(nextMembers);
      setHistory(nextHistory);
      setRosterOverride(nextRoster);
      setAcceptedVersion(latest.version);
      setNeedsReconcile(false);
      setWriteState('ready');
      setMessageKey('projectMemberReconcileRetry');
      const chosen = Number(selectedId);
      if (chosen && effectiveProjectMembers(nextMembers, nextRoster).some(member => member.id === chosen)) {
        setSelectedId('');
        if (accountId) draftState.delete(accountId, 'project-member-add', draftScope);
        setMessageKey('projectMemberAlreadyAdded');
      }
      await onChanged();
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setWriteState(requestState(error));
    }
  };

  const addMember = async (event: React.FormEvent) => {
    event.preventDefault();
    const userId = Number(selectedId);
    if (
      !isLeader ||
      !editableStatuses.includes(project.status) ||
      !Number.isSafeInteger(userId) ||
      userId < 1 ||
      needsReconcile ||
      busyRef.current ||
      membershipBusyRef.current ||
      membershipNeedsReconcile
    )
      return;
    busyRef.current = true;
    const current = session.current();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setWriteState('loading');
    setMessageKey(undefined);
    try {
      const latest = await projectApi.detail(project.id, controller.signal);
      if (!current() || controller.signal.aborted) return;
      if (latest.version !== acceptedVersion || !editableStatuses.includes(latest.status)) {
        setNeedsReconcile(true);
        setWriteState('conflict');
        setMessageKey('projectMemberError');
        return;
      }
      const currentRoster = await teamApi.members(latest.teamId);
      if (!current() || controller.signal.aborted) return;
      if (!currentRoster.some(member => member.role === 'LEADER' && member.user.id === accountId)) {
        setNeedsReconcile(true);
        setWriteState('denied');
        return;
      }
      if (!currentRoster.some(member => member.user.id === userId)) {
        setRosterOverride(currentRoster);
        setNeedsReconcile(true);
        setWriteState('conflict');
        setMessageKey('projectMemberError');
        return;
      }
      const currentMembers = await projectApi.members(project.id, controller.signal);
      if (!current() || controller.signal.aborted) return;
      if (effectiveProjectMembers(currentMembers, currentRoster).some(member => member.id === userId)) {
        setMembers(currentMembers);
        setRosterOverride(currentRoster);
        setSelectedId('');
        if (accountId) draftState.delete(accountId, 'project-member-add', draftScope);
        setWriteState('ready');
        setMessageKey('projectMemberAlreadyAdded');
        return;
      }
      await projectApi.addMember(project.id, userId, latest.version);
      if (!current()) return;
      setSelectedId('');
      if (accountId) draftState.delete(accountId, 'project-member-add', draftScope);
      setWriteState('ready');
      setMessageKey('projectMemberAdded');
      await Promise.all([loadCurrent(), onChanged()]);
    } catch (error) {
      if (!current()) return;
      setWriteState(requestState(error, true));
      setNeedsReconcile(true);
      setMessageKey(requestState(error, true) === 'unknown' ? 'projectMemberUnknown' : 'projectMemberError');
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  const finishProjectLeave = async () => {
    setMembershipEnded(true);
    setMembers([]);
    setHistory([]);
    setMembershipConfirm(undefined);
    setMembershipOperation(undefined);
    setMembershipNeedsReconcile(false);
    setMembershipState('ready');
    setMembershipMessageKey('projectMemberLeft');
    await onChanged();
  };

  const reconcileMembership = async (operation = membershipOperation) => {
    if (!operation) return;
    const current = session.current();
    setMembershipState('loading');
    try {
      const latestProject = await projectApi.detail(project.id);
      if (!current()) return;
      const [latestMembers, latestHistory, latestRoster] = await Promise.all([
        projectApi.members(project.id),
        projectApi.submissionMembers(project.id),
        teamApi.members(latestProject.teamId),
      ]);
      if (!current()) return;
      setMembers(latestMembers);
      setHistory(latestHistory);
      setRosterOverride(latestRoster);
      setAcceptedVersion(latestProject.version);
      setMembershipNeedsReconcile(false);
      setMembershipConfirm(undefined);
      setMembershipOperation(undefined);
      setMembershipState('ready');
      const stillMember = latestMembers.some(member => member.user.id === operation.userId);
      if (!stillMember) {
        if (operation.self) await finishProjectLeave();
        else {
          setMembershipMessageKey('projectMemberRemoved');
          onMemberRemoved?.();
          await onChanged();
        }
      } else {
        setMembershipMessageKey('projectMembershipUnchanged');
        await onChanged();
      }
    } catch (error) {
      if (!current()) return;
      const state = requestState(error);
      if (operation.self && state === 'denied') {
        await finishProjectLeave();
        return;
      }
      setMembershipState(state === 'denied' ? 'denied' : 'unknown');
      setMembershipNeedsReconcile(true);
      setMembershipMessageKey('projectMembershipUnknown');
    }
  };

  const beginMembershipChange = (member: ProjectMemberDTO) => {
    if (!canChangeMembers || membershipBusyRef.current || membershipNeedsReconcile) return;
    const self = member.user.id === accountId;
    if (self && (isLeader || accountRole !== 'STUDENT')) return;
    if (!self && (!isLeader || accountRole !== 'STUDENT')) return;
    const operation = { userId: member.user.id, name: name(member.user), self };
    setMembershipMessageKey(undefined);
    setMembershipOperation(operation);
    setMembershipConfirm(operation);
  };

  const confirmMembershipChange = async (member: ProjectMemberDTO) => {
    const operation = membershipConfirm;
    if (
      !operation ||
      operation.userId !== member.user.id ||
      membershipBusyRef.current ||
      !canChangeMembers ||
      (operation.self && (isLeader || accountRole !== 'STUDENT')) ||
      (!operation.self && (!isLeader || accountRole !== 'STUDENT'))
    )
      return;
    membershipBusyRef.current = true;
    const current = session.current();
    setMembershipState('loading');
    setMembershipMessageKey(undefined);
    setMembershipConfirm(undefined);
    try {
      await projectApi.removeMember(project.id, operation.userId, acceptedVersion);
      if (!current()) return;
      setMembershipNeedsReconcile(false);
      if (operation.self) {
        await finishProjectLeave();
      } else {
        setMembers(currentMembers => currentMembers.filter(currentMember => currentMember.user.id !== operation.userId));
        setMembershipOperation(undefined);
        setMembershipState('ready');
        setMembershipMessageKey('projectMemberRemoved');
        onMemberRemoved?.();
        await onChanged();
      }
    } catch (error) {
      if (!current()) return;
      const failure = membershipWriteFailure(error);
      setMembershipState(failure.state);
      setMembershipMessageKey(failure.messageKey);
      setMembershipNeedsReconcile(failure.needsReconcile);
      if (failure.state === 'unknown') await reconcileMembership(operation);
      else if (!failure.needsReconcile) setMembershipOperation(undefined);
    } finally {
      if (current()) membershipBusyRef.current = false;
    }
  };

  const historyBySubmission = useMemo(() => {
    const grouped = new Map<number, SubmissionMemberDTO[]>();
    history.forEach(member => grouped.set(member.submissionNumber, [...(grouped.get(member.submissionNumber) ?? []), member]));
    return [...grouped.entries()].sort(([left], [right]) => left - right);
  }, [history]);
  const canAdd = isLeader && editableStatuses.includes(project.status);
  const rosterIsAvailable = Boolean(roster);
  const canChangeMembers = accountRole === 'STUDENT' && editableStatuses.includes(project.status) && rosterIsAvailable && !membershipEnded;
  const explicitMemberActive = (userId: number) => Boolean(roster?.some(member => member.user.id === userId));

  return (
    <section className="cf-project-members" aria-labelledby="cf-project-members-heading">
      <h2 id="cf-project-members-heading">{message(locale, 'projectMembersTab')}</h2>
      {loadState !== 'ready' && <RequestState state={loadState} retry={() => void loadCurrent()} />}
      {membershipEnded && (
        <div className="cf-membership-ended">
          <p role="status">{message(locale, 'projectMemberLeft')}</p>
          <a href="/projects">{message(locale, 'projects')}</a>
        </div>
      )}
      {loadState === 'ready' && !membershipEnded && (
        <>
          {project.status === 'COMPLETED' && <p role="status">{message(locale, 'projectMembershipReadOnly')}</p>}
          {(project.status === 'SUBMITTED' || project.status === 'REVIEW') && (
            <p role="status">{message(locale, 'projectMembershipFrozen')}</p>
          )}
          {!editableStatuses.includes(project.status) &&
            project.status !== 'COMPLETED' &&
            project.status !== 'SUBMITTED' &&
            project.status !== 'REVIEW' && <p role="status">{message(locale, 'projectMembershipBlockedState')}</p>}
          <h3>{message(locale, 'projectExplicitMembers')}</h3>
          {members.length ? (
            <ul>
              {members.map(member => {
                const self = member.user.id === accountId;
                const mayLeave = canChangeMembers && self && !isLeader && explicitMemberActive(member.user.id);
                const mayRemove = canChangeMembers && isLeader && !self && explicitMemberActive(member.user.id);
                const confirm = membershipConfirm?.userId === member.user.id ? membershipConfirm : undefined;
                return (
                  <li key={member.id}>
                    {name(member.user)}
                    {(mayLeave || mayRemove) && (
                      <div className="cf-project-membership-actions">
                        <button
                          type="button"
                          disabled={membershipState === 'loading' || membershipNeedsReconcile}
                          onClick={() => beginMembershipChange(member)}
                        >
                          {message(locale, mayLeave ? 'projectMemberLeave' : 'projectMemberRemove')}
                        </button>
                        {confirm && (
                          <div
                            className="cf-membership-confirmation"
                            role="group"
                            aria-label={message(locale, 'projectMemberConfirmAction')}
                          >
                            <p>{message(locale, 'projectMemberConfirm').replace('{name}', confirm.name)}</p>
                            <button
                              type="button"
                              disabled={membershipState === 'loading'}
                              onClick={() => void confirmMembershipChange(member)}
                            >
                              {message(locale, 'projectMemberConfirmAction')}
                            </button>
                            <button
                              type="button"
                              disabled={membershipState === 'loading'}
                              onClick={() => {
                                setMembershipConfirm(undefined);
                                setMembershipOperation(undefined);
                              }}
                            >
                              {message(locale, 'cancel')}
                            </button>
                          </div>
                        )}
                      </div>
                    )}
                  </li>
                );
              })}
            </ul>
          ) : (
            <p>{message(locale, 'empty')}</p>
          )}
          {rosterIsAvailable ? (
            <>
              <h3>{message(locale, 'projectEffectiveMembers')}</h3>
              {effective.length ? (
                <ul>
                  {effective.map(person => (
                    <li key={person.id}>
                      {person.id === leaderId ? `${name(person)} — ${message(locale, 'projectLeader')}` : name(person)}
                    </li>
                  ))}
                </ul>
              ) : (
                <p>{message(locale, 'empty')}</p>
              )}
            </>
          ) : (
            <p role={rosterState === 'loading' ? 'status' : 'alert'}>{message(locale, 'projectTeamRosterUnavailable')}</p>
          )}
          {canAdd && (
            <form className="cf-project-member-form" onSubmit={event => void addMember(event)}>
              <label htmlFor="cf-project-member-select">{message(locale, 'projectMemberSelect')}</label>
              <select
                id="cf-project-member-select"
                value={selectedId}
                onChange={event => updateSelection(event.target.value)}
                disabled={writeState === 'loading' || needsReconcile || membershipState === 'loading' || membershipNeedsReconcile}
              >
                <option value="">{message(locale, 'projectMemberChoose')}</option>
                {selectedId && !candidates.some(candidate => String(candidate.user.id) === selectedId) && (
                  <option value={selectedId} disabled>
                    {message(locale, 'projectMemberUnavailableSelection')}
                  </option>
                )}
                {candidates.map(candidate => (
                  <option key={candidate.id} value={candidate.user.id}>
                    {name(candidate.user)}
                  </option>
                ))}
              </select>
              {rosterIsAvailable && candidates.length === 0 && <p>{message(locale, 'projectMemberNoCandidates')}</p>}
              <button
                type="submit"
                disabled={
                  !selectedId ||
                  !rosterIsAvailable ||
                  writeState === 'loading' ||
                  needsReconcile ||
                  membershipState === 'loading' ||
                  membershipNeedsReconcile
                }
              >
                {message(locale, 'projectAddMember')}
              </button>
            </form>
          )}
          {messageKey && <p role="status">{message(locale, messageKey)}</p>}
          {isLeader && <p role="status">{message(locale, 'projectMembershipLeader')}</p>}
          {membershipMessageKey && (
            <p
              role={
                ['projectMemberLeft', 'projectMemberRemoved', 'projectMembershipUnchanged'].includes(membershipMessageKey)
                  ? 'status'
                  : 'alert'
              }
            >
              {message(locale, membershipMessageKey)}
            </p>
          )}
          {membershipState === 'denied' && <RequestState state="denied" />}
          {membershipState === 'error' && !membershipMessageKey && <RequestState state="error" />}
          {membershipState === 'expired' && <RequestState state="expired" />}
          {membershipNeedsReconcile && (
            <button
              type="button"
              className="cf-link-button"
              disabled={membershipState === 'loading'}
              onClick={() => void reconcileMembership()}
            >
              {message(locale, 'projectMembershipReconcile')}
            </button>
          )}
          {writeState === 'denied' && <RequestState state="denied" />}
          {writeState === 'error' && !messageKey && <RequestState state="error" />}
          {writeState === 'expired' && <RequestState state="expired" />}
          {needsReconcile && (
            <button type="button" className="cf-link-button" disabled={writeState === 'loading'} onClick={() => void reconcile()}>
              {message(locale, 'projectMemberReconcile')}
            </button>
          )}
        </>
      )}
      {historyBySubmission.length > 0 && (
        <section className="cf-project-submission-members" aria-labelledby="cf-project-submission-members-heading">
          <h3 id="cf-project-submission-members-heading">{message(locale, 'projectSubmissionHistory')}</h3>
          {historyBySubmission.map(([number, people]) => (
            <div key={number}>
              <h4>{message(locale, 'projectSubmission').replace('{number}', String(number))}</h4>
              <ul>
                {people.map((person, index) => (
                  <li key={`${number}:${person.user.id}:${index}`}>
                    {name(person.user)}
                    {person.wasLeader ? ` — ${message(locale, 'projectHistoricalLeader')}` : ''}
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </section>
      )}
    </section>
  );
};
