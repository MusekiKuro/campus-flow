import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, MembershipRequestDTO, MilestoneDTO, ProjectDTO, TaskDTO } from 'app/shared/api/campusflow';
import { getAuthSessionIdentity, isAuthSessionIdentityCurrent } from 'app/shared/reducers/auth-session';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatDate, message } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { milestoneApi } from '../milestones/milestone-api';
import { projectApi } from '../projects/project-api';
import { taskApi } from '../tasks/task-api';
import { teamApi } from '../teams/team-api';

const parsePositiveId = (raw: string | undefined): number | undefined => {
  if (!raw || !/^[1-9]\d*$/.test(raw)) return undefined;
  const id = Number(raw);
  return Number.isSafeInteger(id) ? id : undefined;
};

export const NotificationMilestoneTarget = () => {
  const { id: rawId } = useParams();
  const navigate = useNavigate();
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const authenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const milestoneId = parsePositiveId(rawId);
  const authIdentity = getAuthSessionIdentity();
  const ownerKey = `${accountId ?? 0}:${role ?? ''}:${authIdentity.epoch}`;
  const [status, setStatus] = useState<State>('loading');
  const [reloadGeneration, setReloadGeneration] = useState(0);
  const requestIdRef = useRef(0);
  const accountIdRef = useRef(accountId);
  const ownerKeyRef = useRef(ownerKey);
  accountIdRef.current = accountId;
  ownerKeyRef.current = ownerKey;

  useEffect(() => {
    const requestId = ++requestIdRef.current;
    const controller = new AbortController();
    const sessionIdentity = getAuthSessionIdentity();
    const requestOwner = ownerKey;
    const isCurrent = () =>
      requestId === requestIdRef.current &&
      requestOwner === ownerKeyRef.current &&
      accountId === accountIdRef.current &&
      authenticated &&
      isAuthSessionIdentityCurrent(sessionIdentity) &&
      !controller.signal.aborted;
    setStatus('loading');
    if (
      !milestoneId ||
      !Number.isSafeInteger(accountId) ||
      accountId < 1 ||
      !['STUDENT', 'MENTOR', 'ADMIN'].includes(role ?? '') ||
      !authenticated
    ) {
      setStatus('denied');
      return () => controller.abort();
    }

    void (async () => {
      try {
        const milestone: MilestoneDTO = await milestoneApi.get(milestoneId, controller.signal);
        if (!isCurrent()) return;
        if (milestone.id !== milestoneId || !Number.isSafeInteger(milestone.projectId) || milestone.projectId < 1) {
          setStatus('denied');
          return;
        }
        const project: ProjectDTO = await projectApi.detail(milestone.projectId, controller.signal);
        if (!isCurrent()) return;
        if (project.id !== milestone.projectId) {
          setStatus('denied');
          return;
        }
        navigate(`/projects/${project.id}/milestones?milestoneId=${milestone.id}`, { replace: true });
      } catch (error) {
        if (isCurrent()) setStatus(requestState(error));
      }
    })();
    return () => {
      requestIdRef.current += 1;
      controller.abort();
    };
  }, [accountId, authenticated, navigate, ownerKey, reloadGeneration, role, milestoneId]);

  return (
    <section className="cf-page">
      <h1>{message(locale, 'projectMilestonesTab')}</h1>
      <RequestState state={status} retry={() => setReloadGeneration(value => value + 1)} />
    </section>
  );
};

export const NotificationTaskTarget = () => {
  const { id: rawId } = useParams();
  const navigate = useNavigate();
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const authenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const taskId = parsePositiveId(rawId);
  const authIdentity = getAuthSessionIdentity();
  const ownerKey = `${accountId ?? 0}:${role ?? ''}:${authIdentity.epoch}`;
  const [status, setStatus] = useState<State>('loading');
  const [reloadGeneration, setReloadGeneration] = useState(0);
  const requestIdRef = useRef(0);
  const accountIdRef = useRef(accountId);
  const ownerKeyRef = useRef(ownerKey);
  accountIdRef.current = accountId;
  ownerKeyRef.current = ownerKey;

  useEffect(() => {
    const requestId = ++requestIdRef.current;
    const controller = new AbortController();
    const sessionIdentity = getAuthSessionIdentity();
    const requestOwner = ownerKey;
    const isCurrent = () =>
      requestId === requestIdRef.current &&
      requestOwner === ownerKeyRef.current &&
      accountId === accountIdRef.current &&
      authenticated &&
      isAuthSessionIdentityCurrent(sessionIdentity) &&
      !controller.signal.aborted;
    setStatus('loading');
    if (!taskId || !Number.isSafeInteger(accountId) || (role !== 'STUDENT' && role !== 'MENTOR' && role !== 'ADMIN') || !authenticated) {
      setStatus('denied');
      return () => controller.abort();
    }

    void taskApi
      .get(taskId, controller.signal)
      .then((task: TaskDTO) => {
        if (!isCurrent()) return;
        if (task.id !== taskId || !Number.isSafeInteger(task.projectId) || task.projectId < 1) {
          setStatus('denied');
          return;
        }
        navigate(`/projects/${task.projectId}/tasks?task=${task.id}`, { replace: true });
      })
      .catch(error => {
        if (isCurrent()) setStatus(requestState(error));
      });
    return () => {
      requestIdRef.current += 1;
      controller.abort();
    };
  }, [accountId, authenticated, navigate, ownerKey, reloadGeneration, role, taskId]);

  return (
    <section className="cf-page">
      <h1>{message(locale, 'notificationTaskTarget')}</h1>
      <RequestState state={status} retry={() => setReloadGeneration(value => value + 1)} />
    </section>
  );
};

const membershipStatusKey = {
  PENDING: 'membershipStatusPending',
  ACCEPTED: 'membershipStatusAccepted',
  REJECTED: 'membershipStatusRejected',
  CANCELLED: 'membershipStatusCancelled',
} as const;

const membershipKindKey = {
  INVITATION: 'invitationPending',
  JOIN_REQUEST: 'joinRequest',
} as const;

export const NotificationMembershipRequestTarget = () => {
  const { id: rawId } = useParams();
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const authenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const requestId = parsePositiveId(rawId);
  const authIdentity = getAuthSessionIdentity();
  const ownerKey = `${accountId ?? 0}:${role ?? ''}:${authIdentity.epoch}`;
  const [request, setRequest] = useState<MembershipRequestDTO>();
  const [requestOwnerKey, setRequestOwnerKey] = useState('');
  const [linkKind, setLinkKind] = useState<'invitee' | 'leader' | undefined>();
  const [status, setStatus] = useState<State>('loading');
  const requestGenerationRef = useRef(0);
  const currentOwnerKeyRef = useRef(ownerKey);
  const accountIdRef = useRef(accountId);
  const authenticatedRef = useRef(authenticated);
  currentOwnerKeyRef.current = ownerKey;
  accountIdRef.current = accountId;
  authenticatedRef.current = authenticated;
  const visibleRequest = requestOwnerKey === ownerKey ? request : undefined;
  const visibleLinkKind = requestOwnerKey === ownerKey ? linkKind : undefined;
  const visibleStatus: State = requestOwnerKey === ownerKey ? status : 'loading';

  const load = useCallback(async () => {
    const generation = ++requestGenerationRef.current;
    const requestOwner = ownerKey;
    const isCurrent = () =>
      generation === requestGenerationRef.current &&
      requestOwner === currentOwnerKeyRef.current &&
      accountId === accountIdRef.current &&
      authenticatedRef.current &&
      isAuthSessionIdentityCurrent(authIdentity);
    setStatus('loading');
    setRequest(undefined);
    setLinkKind(undefined);
    if (!requestId || !Number.isSafeInteger(accountId) || role !== 'STUDENT' || !authenticated) {
      if (isCurrent()) {
        setRequestOwnerKey(requestOwner);
        setStatus('denied');
      }
      return;
    }
    try {
      const history = await teamApi.requestHistory();
      if (!isCurrent()) return;
      const current = history.find(item => item.id === requestId);
      if (!current) {
        setRequestOwnerKey(requestOwner);
        setStatus('denied');
        return;
      }
      const ownRequest = current.student.id === accountId || current.initiator.id === accountId;
      if (ownRequest) {
        setRequest(current);
        setRequestOwnerKey(requestOwner);
        setLinkKind(
          current.kind === 'INVITATION' && current.student.id === accountId && current.status === 'PENDING' ? 'invitee' : undefined,
        );
        setStatus('ready');
        return;
      }
      if (current.kind !== 'JOIN_REQUEST' || current.status !== 'PENDING') {
        setRequestOwnerKey(requestOwner);
        setStatus('denied');
        return;
      }
      const team = await teamApi.detail(current.teamId);
      if (!isCurrent()) return;
      if (team.leaderId !== accountId) {
        setRequestOwnerKey(requestOwner);
        setStatus('denied');
        return;
      }
      setRequest(current);
      setRequestOwnerKey(requestOwner);
      setLinkKind('leader');
      setStatus('ready');
    } catch (error) {
      if (isCurrent()) {
        setRequestOwnerKey(requestOwner);
        setStatus(requestState(error));
      }
    }
  }, [accountId, authenticated, authIdentity.epoch, authIdentity.token, ownerKey, requestId, role]);

  useEffect(() => {
    void load();
    return () => {
      requestGenerationRef.current += 1;
    };
  }, [accountId, authenticated, load, ownerKey, rawId, role]);

  return (
    <section className="cf-page cf-membership-target">
      <h1>{message(locale, 'notificationMembershipTarget')}</h1>
      <RequestState state={visibleStatus} retry={() => void load()} />
      {visibleRequest && visibleStatus === 'ready' && (
        <>
          <dl className="cf-current">
            <dt>{message(locale, 'notificationRequestKind')}</dt>
            <dd>{message(locale, membershipKindKey[visibleRequest.kind])}</dd>
            <dt>{message(locale, 'notificationRequestStatus')}</dt>
            <dd>{message(locale, membershipStatusKey[visibleRequest.status])}</dd>
            <dt>{message(locale, 'adminCreated')}</dt>
            <dd>{formatDate(visibleRequest.createdAt, locale)}</dd>
          </dl>
          {visibleLinkKind === 'invitee' && <Link to="/teams">{message(locale, 'notificationViewInvitations')}</Link>}
          {visibleLinkKind === 'leader' && (
            <Link to={`/teams/${visibleRequest.teamId}`}>{message(locale, 'notificationReviewJoinRequest')}</Link>
          )}
        </>
      )}
    </section>
  );
};
