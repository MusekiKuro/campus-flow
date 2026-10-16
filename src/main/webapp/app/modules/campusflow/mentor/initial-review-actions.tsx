import React, { useEffect, useRef, useState } from 'react';
import axios from 'axios';
import { useAppSelector } from 'app/config/store';
import type { Locale, ProjectDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { useTeamSession } from '../teams/team-session';
import { mentorApi } from './mentor-api';
import { mentorText } from './mentor-copy';
import './mentor.scss';

type ReviewAction = 'approve' | 'reject';

const reasonProblem = (error: unknown): boolean => {
  if (!axios.isAxiosError(error) || error.response?.status !== 400) return false;
  const fieldErrors = (error.response.data as { fieldErrors?: { field?: string }[] } | undefined)?.fieldErrors;
  return fieldErrors?.some(item => item.field === 'reason') || false;
};

export const InitialReviewActions = ({ project, onChanged }: { project: ProjectDTO; onChanged: () => void }) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const [reason, setReason] = useState('');
  const [writeState, setWriteState] = useState<State>('ready');
  const [fieldError, setFieldError] = useState(false);
  const [observed, setObserved] = useState<ProjectDTO>();
  const [reconciledVersion, setReconciledVersion] = useState<number>();
  const [notice, setNotice] = useState('');
  const busyRef = useRef(false);
  const readAbortRef = useRef<AbortController | undefined>(undefined);
  const scopeRef = useRef('');
  const localeRef = useRef(locale);
  const scope = `${accountId}:${project.id}:${locale}`;
  scopeRef.current = scope;
  localeRef.current = locale;
  const allowed = role === 'MENTOR' && accountId === project.mentorId && project.status === 'SUBMITTED';
  const latestProject = observed || project;
  const expectedVersion = reconciledVersion ?? project.version;
  const isCurrent = (current: () => boolean, expectedScope: string) => current() && scopeRef.current === expectedScope;

  useEffect(() => {
    const saved = accountId
      ? (draftState.get(accountId, 'initial-review', String(project.id)) as { reason?: string } | undefined)
      : undefined;
    setReason(saved?.reason || '');
    setWriteState('ready');
    setFieldError(false);
    setObserved(undefined);
    setReconciledVersion(undefined);
    setNotice('');
  }, [accountId, project.id]);

  useEffect(() => () => readAbortRef.current?.abort(), [accountId, project.id, locale]);

  const updateReason = (value: string) => {
    setReason(value);
    setFieldError(false);
    setNotice('');
    if (accountId) draftState.set(accountId, 'initial-review', String(project.id), { reason: value });
  };

  const readOutcome = async (action?: ReviewAction, baseVersion = expectedVersion) => {
    const current = session.current();
    const expectedScope = scope;
    readAbortRef.current?.abort();
    const controller = new AbortController();
    readAbortRef.current = controller;
    try {
      const fresh = await mentorApi.detail(project.id, controller.signal);
      if (!isCurrent(current, expectedScope) || controller.signal.aborted) return;
      setObserved(fresh);
      if (action && fresh.status === (action === 'approve' ? 'APPROVED' : 'REJECTED')) {
        setWriteState('ready');
        setNotice(mentorText(locale, 'actionComplete'));
        draftState.delete(accountId, 'initial-review', String(project.id));
        setReason('');
        onChanged();
      } else if (fresh.status === 'SUBMITTED' && fresh.version === baseVersion && fresh.mentorId === accountId) {
        setWriteState('ready');
        setNotice(mentorText(locale, 'unchanged'));
      } else {
        setWriteState('conflict');
        setNotice(mentorText(locale, 'conflict'));
      }
    } catch (error) {
      if (!isCurrent(current, expectedScope) || controller.signal.aborted) return;
      const state = requestState(error);
      setWriteState(state === 'expired' || state === 'denied' || state === 'conflict' ? state : 'unknown');
      setNotice(
        state === 'expired'
          ? mentorText(locale, 'expired')
          : state === 'denied'
            ? mentorText(locale, 'denied')
            : mentorText(locale, 'unknown'),
      );
    }
  };

  const submit = async (action: ReviewAction) => {
    if (busyRef.current || writeState === 'loading' || writeState === 'unknown' || writeState === 'conflict' || !allowed) return;
    const cleanReason = reason.trim();
    if (action === 'reject' && !cleanReason) {
      setFieldError(true);
      setNotice('');
      return;
    }
    busyRef.current = true;
    setWriteState('loading');
    setNotice('');
    setFieldError(false);
    const current = session.current();
    const expectedScope = scope;
    try {
      const result =
        action === 'approve'
          ? await mentorApi.approve(project.id, { expectedVersion })
          : await mentorApi.reject(project.id, { expectedVersion, reason: cleanReason });
      if (!isCurrent(current, expectedScope)) return;
      setWriteState('ready');
      setNotice(mentorText(locale, 'actionComplete'));
      setObserved(result);
      draftState.delete(accountId, 'initial-review', String(project.id));
      setReason('');
      onChanged();
    } catch (error) {
      if (!isCurrent(current, expectedScope)) return;
      const state = requestState(error, true);
      if (state === 'unknown') {
        setWriteState('unknown');
        setNotice(mentorText(locale, 'unknown'));
        await readOutcome(action, expectedVersion);
      } else if (state === 'conflict') {
        setWriteState('conflict');
        setNotice(mentorText(locale, 'conflict'));
        await readOutcome(undefined, expectedVersion);
      } else {
        setWriteState(state);
        setNotice(
          reasonProblem(error)
            ? mentorText(locale, 'reasonRequired')
            : state === 'expired'
              ? mentorText(locale, 'expired')
              : state === 'denied'
                ? mentorText(locale, 'denied')
                : mentorText(locale, 'actionError'),
        );
        setFieldError(reasonProblem(error));
      }
    } finally {
      busyRef.current = false;
      if (current() && scopeRef.current !== expectedScope) {
        setWriteState('unknown');
        setNotice(mentorText(localeRef.current, 'unknown'));
      }
    }
  };

  const reconcile = () => {
    if (observed?.status === 'SUBMITTED' && observed.mentorId === accountId) {
      setReconciledVersion(observed.version);
      setWriteState('ready');
      setNotice('');
    }
  };

  if (!allowed) return <p className="cf-mentor-muted">{mentorText(locale, 'unavailable')}</p>;
  const actionConfirmed = notice === mentorText(locale, 'actionComplete');
  const blocked =
    writeState === 'loading' ||
    writeState === 'unknown' ||
    writeState === 'conflict' ||
    writeState === 'expired' ||
    writeState === 'denied' ||
    actionConfirmed;
  return (
    <section className="cf-mentor-actions" aria-labelledby={`cf-mentor-review-${project.id}`}>
      <h2 id={`cf-mentor-review-${project.id}`}>{mentorText(locale, 'titleSubmitted')}</h2>
      <label htmlFor={`cf-mentor-reason-${project.id}`}>{mentorText(locale, 'rejectReason')}</label>
      <textarea
        id={`cf-mentor-reason-${project.id}`}
        value={reason}
        maxLength={10000}
        disabled={actionConfirmed}
        onChange={event => updateReason(event.target.value)}
        aria-invalid={fieldError}
        aria-describedby={fieldError ? `cf-mentor-reason-error-${project.id}` : undefined}
      />
      {fieldError && (
        <p className="cf-mentor-field-error" id={`cf-mentor-reason-error-${project.id}`} role="alert">
          {mentorText(locale, 'reasonRequired')}
        </p>
      )}
      {notice && (
        <p className="cf-mentor-notice" role="alert">
          {notice}
        </p>
      )}
      {writeState === 'unknown' && (
        <button type="button" className="cf-mentor-secondary" onClick={() => void readOutcome()}>
          {mentorText(locale, 'retryRead')}
        </button>
      )}
      {writeState === 'conflict' && !observed && (
        <button type="button" className="cf-mentor-secondary" onClick={() => void readOutcome()}>
          {mentorText(locale, 'retryRead')}
        </button>
      )}
      {writeState === 'conflict' && observed?.status === 'SUBMITTED' && observed.mentorId === accountId && (
        <button type="button" className="cf-mentor-secondary" onClick={reconcile}>
          {mentorText(locale, 'reconcile')}
        </button>
      )}
      {observed && observed.status !== 'SUBMITTED' && <p className="cf-mentor-muted">{mentorText(locale, 'changed')}</p>}
      <div className="cf-mentor-actions-row">
        <button type="button" className="cf-mentor-primary" disabled={blocked} onClick={() => void submit('approve')}>
          {mentorText(locale, 'approve')}
        </button>
        <button type="button" className="cf-mentor-secondary" disabled={blocked} onClick={() => void submit('reject')}>
          {mentorText(locale, 'reject')}
        </button>
      </div>
      {latestProject.version !== project.version && <span className="cf-mentor-version">v{latestProject.version}</span>}
    </section>
  );
};
