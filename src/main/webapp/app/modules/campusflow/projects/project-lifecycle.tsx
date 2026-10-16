import React, { useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { Locale, ProjectDTO, ProjectStatus, SubmissionReadinessDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from '../teams/team-api';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';

type LeaderAction = 'submit' | 'withdraw' | 'revise' | 'start' | 'final';
const actionForStatus: Partial<Record<ProjectStatus, LeaderAction>> = {
  DRAFT: 'submit',
  SUBMITTED: 'withdraw',
  REJECTED: 'revise',
  APPROVED: 'start',
  IN_PROGRESS: 'final',
};
const actionText: Record<LeaderAction, MessageKey> = {
  submit: 'projectActionSubmit',
  withdraw: 'projectActionWithdraw',
  revise: 'projectActionRevise',
  start: 'projectActionStart',
  final: 'projectFinalSubmit',
};

export const ProjectLifecycle = ({
  project,
  isLeader,
  onChanged,
}: {
  project: ProjectDTO;
  isLeader: boolean;
  onChanged: () => void | Promise<void>;
}) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const [readiness, setReadiness] = useState<SubmissionReadinessDTO>();
  const [readinessState, setReadinessState] = useState<State>('loading');
  const [actionState, setActionState] = useState<State>('ready');
  const [needsReconcile, setNeedsReconcile] = useState(false);
  const [messageKey, setMessageKey] = useState<'projectActionConflict' | 'projectActionUnknown' | 'projectActionBadRequest'>();
  const busyRef = useRef(false);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const action = actionForStatus[project.status];

  useEffect(() => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    if (project.status !== 'IN_PROGRESS') {
      setReadiness(undefined);
      setReadinessState('ready');
      return () => controller.abort();
    }
    const current = session.capture();
    setReadinessState('loading');
    void projectApi.readiness(project.id, controller.signal).then(
      value => {
        if (!current() || controller.signal.aborted) return;
        setReadiness(value);
        setReadinessState('ready');
      },
      error => {
        if (!current() || controller.signal.aborted) return;
        setReadiness(undefined);
        setReadinessState(requestState(error));
      },
    );
    return () => controller.abort();
  }, [accountId, project.id, project.status, project.version]);

  useEffect(() => () => abortRef.current?.abort(), [accountId, project.id]);

  const reconcile = async () => {
    const current = session.current();
    setActionState('loading');
    try {
      await onChanged();
      if (!current()) return;
      setNeedsReconcile(false);
      setMessageKey(undefined);
      setActionState('ready');
    } catch (error) {
      if (!current()) return;
      setActionState(requestState(error));
    }
  };

  const runAction = async () => {
    if (!isLeader || !action || needsReconcile || busyRef.current) return;
    busyRef.current = true;
    const current = session.current();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setActionState('loading');
    setMessageKey(undefined);
    try {
      const latest = await projectApi.detail(project.id, controller.signal);
      if (!current()) return;
      if (latest.version !== project.version || latest.status !== project.status) {
        setNeedsReconcile(true);
        setMessageKey('projectActionConflict');
        setActionState('conflict');
        return;
      }

      const roster = await teamApi.members(latest.teamId);
      if (!current()) return;
      if (!roster.some(member => member.role === 'LEADER' && member.user.id === accountId)) {
        setNeedsReconcile(true);
        setMessageKey('projectActionConflict');
        setActionState('denied');
        return;
      }

      if (action === 'final') {
        const gates = await projectApi.readiness(project.id, controller.signal);
        if (!current()) return;
        setReadiness(gates);
        setReadinessState('ready');
        if (gates.taskCount < 1 || !gates.allTasksDone || !gates.allMilestonesCompleted) {
          setActionState('ready');
          return;
        }
        await projectApi.finalSubmit(project.id, latest.version);
      } else {
        await projectApi.action(project.id, action, { expectedVersion: latest.version });
      }
      if (!current()) return;
      await onChanged();
      if (!current()) return;
      setActionState('ready');
      setNeedsReconcile(false);
    } catch (error) {
      if (!current()) return;
      const next = requestState(error, true);
      setActionState(next);
      if (next === 'conflict') {
        setNeedsReconcile(true);
        setMessageKey('projectActionConflict');
      } else if (next === 'unknown') {
        setNeedsReconcile(true);
        setMessageKey('projectActionUnknown');
      } else if (next === 'error') {
        setNeedsReconcile(true);
        setMessageKey('projectActionBadRequest');
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  if (!isLeader || !action) return null;
  const gatesReady = Boolean(readiness && readiness.taskCount >= 1 && readiness.allTasksDone && readiness.allMilestonesCompleted);
  const showReadiness = project.status === 'IN_PROGRESS';

  return (
    <section className="cf-project-lifecycle" aria-labelledby="cf-project-lifecycle-heading">
      <h2 id="cf-project-lifecycle-heading">{message(locale, 'projectLeaderActions')}</h2>
      {showReadiness && readinessState === 'ready' && readiness && (
        <ul className="cf-project-gates">
          <li data-ready={readiness.taskCount >= 1}>
            {message(locale, 'projectGateTasksExist')}: {readiness.taskCount}
          </li>
          <li data-ready={readiness.allTasksDone}>{message(locale, 'projectGateTasksDone')}</li>
          <li data-ready={readiness.allMilestonesCompleted}>{message(locale, 'projectGateMilestonesDone')}</li>
        </ul>
      )}
      {showReadiness && readinessState !== 'ready' && <RequestState state={readinessState} />}
      {showReadiness && readiness && !gatesReady && <p>{message(locale, 'projectFinalNotReady')}</p>}
      {project.problemFlag && <p className="cf-project-notice">{message(locale, 'projectProblemFlagNote')}</p>}
      <div className="cf-project-actions">
        <button
          type="button"
          onClick={() => void runAction()}
          disabled={
            actionState === 'loading' ||
            actionState === 'expired' ||
            actionState === 'denied' ||
            needsReconcile ||
            (action === 'final' && (!gatesReady || readinessState !== 'ready'))
          }
        >
          {message(locale, actionText[action])}
        </button>
      </div>
      {messageKey && <p role="alert">{message(locale, messageKey)}</p>}
      {actionState === 'denied' && <RequestState state="denied" />}
      {needsReconcile && (
        <button type="button" className="cf-link-button" disabled={actionState === 'loading'} onClick={() => void reconcile()}>
          {message(locale, 'projectActionReconcile')}
        </button>
      )}
      {actionState === 'error' && !messageKey && <RequestState state="error" />}
      {actionState === 'expired' && <RequestState state="expired" />}
    </section>
  );
};
