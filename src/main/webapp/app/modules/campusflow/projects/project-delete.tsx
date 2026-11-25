import React, { useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, ProjectDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { message } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from '../teams/team-api';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';

export const ProjectDelete = ({
  project,
  isLeader,
  onChanged,
}: {
  project: ProjectDTO;
  isLeader: boolean;
  onChanged: () => void | Promise<void>;
}) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const account = useAppSelector(state => state.authentication.account);
  const session = useTeamSession(account.id, project.id);
  const navigate = useNavigate();
  const [confirmationVersion, setConfirmationVersion] = useState<number>();
  const [reason, setReason] = useState('');
  const [state, setState] = useState<State>('ready');
  const [needsReload, setNeedsReload] = useState(false);
  const busyRef = useRef(false);
  const isAdmin = account.role === 'ADMIN';
  const allowed = (value: ProjectDTO) =>
    isAdmin
      ? value.status !== 'REVIEW' && value.status !== 'COMPLETED'
      : account.role === 'STUDENT' && isLeader && (value.status === 'DRAFT' || value.status === 'REJECTED');
  const confirming = confirmationVersion !== undefined;
  const reasonValid = !isAdmin || (reason.trim().length > 0 && reason.trim().length <= 10000);

  const reload = async () => {
    if (busyRef.current) return;
    busyRef.current = true;
    const current = session.current();
    setState('loading');
    try {
      await onChanged();
      if (!current()) return;
      setConfirmationVersion(undefined);
      setNeedsReload(false);
      setState('ready');
    } catch (error) {
      if (current()) setState(requestState(error));
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  const remove = async () => {
    if (!confirming || !allowed(project) || !reasonValid || needsReload || busyRef.current) return;
    busyRef.current = true;
    const current = session.current();
    setState('loading');
    let writing = false;
    try {
      const latest = await projectApi.detail(project.id);
      if (!current()) return;
      if (latest.version !== confirmationVersion || !allowed(latest)) {
        setNeedsReload(true);
        setState('conflict');
        return;
      }
      if (!isAdmin) {
        const roster = await teamApi.members(latest.teamId);
        if (!current()) return;
        if (!roster.some(member => member.role === 'LEADER' && member.user.id === account.id)) {
          setNeedsReload(true);
          setState('denied');
          return;
        }
      }
      writing = true;
      await projectApi.remove(project.id, confirmationVersion, isAdmin ? reason.trim() : undefined);
      if (current()) navigate('/projects', { replace: true });
    } catch (error) {
      if (!current()) return;
      const next = requestState(error, writing);
      setState(next);
      setNeedsReload(next === 'conflict' || next === 'unknown' || next === 'denied');
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  if (!allowed(project)) return null;
  const busy = state === 'loading';
  const blocked = needsReload || state === 'expired' || state === 'denied';

  return (
    <section className="cf-project-delete cf-project-lifecycle" aria-labelledby="cf-project-delete-heading">
      <h2 id="cf-project-delete-heading">{message(locale, 'projectDelete')}</h2>
      {!confirming ? (
        <button type="button" onClick={() => setConfirmationVersion(project.version)}>
          {message(locale, 'projectDelete')}
        </button>
      ) : (
        <form
          className="cf-project-delete-confirmation"
          aria-label={message(locale, 'projectDeleteConfirm')}
          onSubmit={event => {
            event.preventDefault();
            void remove();
          }}
        >
          <p>{message(locale, 'projectDeleteWarning').replace('{title}', project.title)}</p>
          {isAdmin && (
            <label htmlFor="cf-project-delete-reason">
              {message(locale, 'projectDeleteReason')}
              <textarea
                id="cf-project-delete-reason"
                value={reason}
                onChange={event => setReason(event.target.value)}
                required
                maxLength={10000}
                disabled={busy || blocked}
                rows={3}
              />
            </label>
          )}
          <div className="cf-project-actions">
            <button type="submit" disabled={busy || blocked || !reasonValid}>
              {message(locale, 'projectDeleteConfirm')}
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => {
                setConfirmationVersion(undefined);
                setReason('');
                if (!needsReload) setState('ready');
              }}
            >
              {message(locale, 'cancel')}
            </button>
          </div>
        </form>
      )}
      {state === 'conflict' ? (
        <p role="alert">{message(locale, 'projectDeleteConflict')}</p>
      ) : state === 'unknown' ? (
        <p role="alert">{message(locale, 'projectDeleteUnknown')}</p>
      ) : (
        <RequestState state={state} />
      )}
      {needsReload && state !== 'denied' && state !== 'expired' && (
        <button className="cf-link-button" type="button" disabled={busy} onClick={() => void reload()}>
          {message(locale, 'projectActionReconcile')}
        </button>
      )}
      {(needsReload || state === 'denied') && <Link to="/projects">{message(locale, 'projects')}</Link>}
    </section>
  );
};
