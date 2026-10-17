import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { CommentDTO, GlobalRole, Locale, MentorFeedbackDTO, ProjectDTO, UserSummaryDTO } from 'app/shared/api/campusflow';
import { RequestState as SharedRequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { requestState, type RequestState } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { CfIcon } from '../shared/cf-icon';
import { canCreateComment, canCreateFeedback, canManageProblemFlag, commentPermissions } from './discussion-policy';
import { discussionApi } from './discussion-api';
import { discussionText, type DiscussionCopyKey } from './discussion-copy';
import './discussion.scss';

type ThreadProps = { project: ProjectDTO; taskId?: number; onChanged?: () => void };
type ThreadWriteKind = 'create' | 'update' | 'delete';
type ThreadIssue = {
  kind: ThreadWriteKind;
  state: 'conflict' | 'unknown';
  commentId?: number;
  draft?: string;
  refreshed: boolean;
  missing: boolean;
};
type FeedbackIssue = { state: 'conflict' | 'unknown'; refreshed: boolean };
type FlagIssue = { state: 'conflict' | 'unknown'; refreshed: boolean };

const actorName = (person: UserSummaryDTO): string => `${person.firstName} ${person.lastName}`.trim();

const dateTimeLabel = (value: string, locale: Locale): string => {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat(locale === 'kk' ? 'kk-KZ' : locale === 'ru' ? 'ru-RU' : 'en-GB', {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(date);
};

const useIdentity = () => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role) as GlobalRole | undefined;
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return { accountId, role, locale };
};

const LocalState = ({ state, locale, retry }: { state: RequestState; locale: Locale; retry?: () => void }) => {
  if (state === 'ready') return null;
  if (state === 'loading')
    return (
      <p className="cf-discussion-status" role="status">
        {discussionText(locale, 'loading')}
      </p>
    );
  if (state === 'empty') return <p className="cf-discussion-status">{discussionText(locale, 'empty')}</p>;
  return (
    <div className="cf-discussion-status" role="alert">
      {state === 'denied' || state === 'expired' ? (
        <p>{discussionText(locale, state)}</p>
      ) : (
        <SharedRequestState state={state} retry={retry} />
      )}
    </div>
  );
};

const Thread = ({ project, taskId, onChanged }: ThreadProps) => {
  const { accountId, role: selectedRole, locale } = useIdentity();
  const role = selectedRole ?? 'ADMIN';
  const session = useTeamSession(accountId, project.id);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const scope = `${accountId ?? 'anonymous'}:${locale}:${project.id}:${taskId ?? 'project'}`;
  const scopeRef = useRef(scope);
  scopeRef.current = scope;
  const draftKey = `${project.id}:${taskId ?? 'project'}`;
  const controllerRef = useRef<AbortController | undefined>(undefined);
  const reconcileControllerRef = useRef<AbortController | undefined>(undefined);
  const epochRef = useRef(0);
  const busyRef = useRef(false);
  const [comments, setComments] = useState<CommentDTO[]>([]);
  const [freshProject, setFreshProject] = useState<ProjectDTO>();
  const [readState, setReadState] = useState<RequestState>('loading');
  const [loadedScope, setLoadedScope] = useState('');
  const [draftText, setDraftText] = useState('');
  const [recoveredDraft, setRecoveredDraft] = useState('');
  const [recoveredOwner, setRecoveredOwner] = useState(accountId);
  const [editText, setEditText] = useState('');
  const [editingId, setEditingId] = useState<number>();
  const [confirmDeleteId, setConfirmDeleteId] = useState<number>();
  const [writeState, setWriteState] = useState<RequestState>('ready');
  const [writeError, setWriteError] = useState<DiscussionCopyKey>();
  const [notice, setNotice] = useState<DiscussionCopyKey>();
  const [issue, setIssue] = useState<ThreadIssue>();
  const [writeOwner, setWriteOwner] = useState(accountId);
  const [versionOverrides, setVersionOverrides] = useState<Record<string, number>>({});
  const visible = loadedScope === scope;
  const visibleComments = visible && readState === 'ready' ? comments : [];
  const visibleState = visible ? readState : 'loading';
  const activeDraft = writeOwner === accountId ? draftText : '';
  const activeRecoveredDraft = visible && recoveredOwner === accountId ? recoveredDraft : '';
  const activeEditText = writeOwner === accountId ? editText : '';
  const currentProject = freshProject?.id === project.id && freshProject.version > project.version ? freshProject : project;

  const rememberDraft = (value: string) => {
    setWriteOwner(accountId);
    setDraftText(value);
    if (accountId !== undefined) draftState.set(accountId, 'discussion-comment', draftKey, { text: value });
  };

  const discardDraft = useCallback(() => {
    setWriteOwner(accountId);
    setDraftText('');
    if (accountId !== undefined) draftState.delete(accountId, 'discussion-comment', draftKey);
  }, [accountId, draftKey]);

  const load = useCallback(
    async (preserveVisible = false): Promise<{ rows?: CommentDTO[]; project?: ProjectDTO }> => {
      const requestScope = scope;
      const epoch = ++epochRef.current;
      controllerRef.current?.abort();
      const controller = new AbortController();
      controllerRef.current = controller;
      const current = sessionRef.current.capture();
      if (!preserveVisible) {
        setComments([]);
        setFreshProject(undefined);
        setLoadedScope('');
        setReadState('loading');
      }
      try {
        const [rows, loadedProject] = await Promise.all([
          discussionApi.comments(project.id, taskId, controller.signal),
          discussionApi.project(project.id, controller.signal),
        ]);
        if (!current() || epoch !== epochRef.current || requestScope !== scopeRef.current) return {};
        if (loadedProject.id !== project.id || rows.some(row => row.projectId !== project.id || row.taskId !== taskId)) {
          setComments([]);
          setFreshProject(undefined);
          setLoadedScope(requestScope);
          setReadState('denied');
          if (accountId !== undefined) {
            draftState.delete(accountId, 'discussion-comment', draftKey);
            draftState.delete(accountId, 'discussion-recovered-comment', draftKey);
          }
          setRecoveredDraft('');
          return {};
        }
        setComments(rows);
        setFreshProject(loadedProject);
        setLoadedScope(requestScope);
        setReadState('ready');
        if (!preserveVisible) {
          setWriteOwner(accountId);
          const saved =
            accountId === undefined
              ? undefined
              : (draftState.get(accountId, 'discussion-comment', draftKey) as { text?: string } | undefined);
          setDraftText(saved?.text ?? '');
        }
        return { rows, project: loadedProject };
      } catch (error) {
        if (!current() || epoch !== epochRef.current || requestScope !== scopeRef.current) return {};
        const next = requestState(error);
        if (next === 'denied' || next === 'expired') {
          setComments([]);
          setFreshProject(undefined);
          setEditingId(undefined);
          setEditText('');
          setIssue(undefined);
          setRecoveredDraft('');
          if (accountId !== undefined) {
            draftState.delete(accountId, 'discussion-comment', draftKey);
            draftState.delete(accountId, 'discussion-recovered-comment', draftKey);
          }
        }
        setLoadedScope(requestScope);
        setReadState(next);
        return {};
      }
    },
    [accountId, draftKey, project.id, scope, taskId],
  );

  useEffect(() => {
    void load();
    return () => {
      epochRef.current += 1;
      controllerRef.current?.abort();
      reconcileControllerRef.current?.abort();
    };
  }, [load]);

  useEffect(() => {
    setWriteState('ready');
    setWriteError(undefined);
    setNotice(undefined);
    setIssue(undefined);
    setVersionOverrides({});
    setEditingId(undefined);
    setEditText('');
    setConfirmDeleteId(undefined);
    setRecoveredOwner(accountId);
    const savedRecovered =
      accountId === undefined
        ? undefined
        : (draftState.get(accountId, 'discussion-recovered-comment', draftKey) as { text?: string } | undefined);
    setRecoveredDraft(savedRecovered?.text ?? '');
  }, [accountId, draftKey, scope]);

  useEffect(() => {
    if (project.status === 'COMPLETED') discardDraft();
  }, [accountId, discardDraft, draftKey, project.status]);

  useEffect(() => {
    setVersionOverrides({});
  }, [project.version]);

  const clearOnDenied = (next: RequestState) => {
    setWriteState(next);
    setWriteError(undefined);
    if (next === 'denied' || next === 'expired') {
      setComments([]);
      setFreshProject(undefined);
      setLoadedScope(scope);
      setReadState(next);
      setIssue(undefined);
      setEditingId(undefined);
      setRecoveredDraft('');
      if (accountId !== undefined) {
        draftState.delete(accountId, 'discussion-comment', draftKey);
        draftState.delete(accountId, 'discussion-recovered-comment', draftKey);
      }
    }
  };

  const failWrite = (error: unknown, failed: Omit<ThreadIssue, 'state' | 'refreshed' | 'missing'>) => {
    const next = requestState(error, true);
    setWriteState(next);
    if (next === 'conflict' || next === 'unknown') {
      setIssue({ ...failed, state: next, refreshed: false, missing: false });
      setWriteError(undefined);
    } else if (next === 'error') {
      setWriteError(next === 'error' && (error as { response?: { status?: number } })?.response?.status === 400 ? 'validation' : 'error');
    } else clearOnDenied(next);
  };

  const startEdit = (comment: CommentDTO) => {
    setNotice(undefined);
    setWriteError(undefined);
    setEditingId(comment.id);
    setEditText(comment.text);
  };

  const refreshIssue = async () => {
    if (!issue || busyRef.current) return;
    busyRef.current = true;
    setWriteState('loading');
    setWriteError(undefined);
    const current = sessionRef.current.current();
    const requestScope = scope;
    reconcileControllerRef.current?.abort();
    const controller = new AbortController();
    reconcileControllerRef.current = controller;
    try {
      const [rows, reconciledProject] = await Promise.all([
        discussionApi.comments(project.id, taskId, controller.signal),
        discussionApi.project(project.id, controller.signal),
      ]);
      if (!current() || requestScope !== scopeRef.current || reconciledProject.id !== project.id) return;
      if (rows.some(row => row.projectId !== project.id || row.taskId !== taskId)) {
        setComments([]);
        setReadState('denied');
        setLoadedScope(requestScope);
        setIssue(undefined);
        setRecoveredDraft('');
        if (accountId !== undefined) draftState.delete(accountId, 'discussion-recovered-comment', draftKey);
        return;
      }
      setComments(rows);
      setFreshProject(reconciledProject);
      setReadState('ready');
      setLoadedScope(requestScope);
      const missing = issue.kind !== 'create' && !rows.some(row => row.id === issue.commentId);
      if (missing && issue.kind === 'update' && issue.draft && accountId !== undefined) {
        setRecoveredOwner(accountId);
        setRecoveredDraft(issue.draft);
        draftState.set(accountId, 'discussion-recovered-comment', draftKey, { text: issue.draft });
      }
      setIssue({ ...issue, refreshed: true, missing });
      setNotice('refreshed');
      setWriteState(issue.state);
    } catch (error) {
      if (!current() || requestScope !== scopeRef.current) return;
      const next = requestState(error);
      if (next === 'denied' || next === 'expired') clearOnDenied(next);
      else setWriteState(next);
    } finally {
      busyRef.current = false;
    }
  };

  const reconcileIssue = () => {
    if (!issue?.refreshed || issue.missing) {
      if (issue?.missing) {
        setNotice(issue.kind === 'delete' ? 'deleteObserved' : 'missingComment');
        setIssue(undefined);
        setWriteState('ready');
      }
      return;
    }
    if (issue.kind === 'create') {
      if (!freshProject || freshProject.id !== project.id) return;
      setVersionOverrides(previous => ({ ...previous, project: freshProject.version }));
      setIssue(undefined);
      setWriteState('ready');
      setNotice('refreshed');
      return;
    }
    const freshComment = comments.find(row => row.id === issue.commentId);
    if (!freshComment) {
      setIssue({ ...issue, missing: true });
      return;
    }
    setVersionOverrides(previous => ({ ...previous, [String(freshComment.id)]: freshComment.version }));
    setIssue(undefined);
    setWriteState('ready');
    setNotice('refreshed');
  };

  const submitComment = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busyRef.current || issue || !visible || visibleState !== 'ready') return;
    const text = activeDraft.trim();
    if (!text) {
      setWriteError('textRequired');
      return;
    }
    if (text.length > 10000) {
      setWriteError('tooLong');
      return;
    }
    if (!canCreateComment(role, accountId, currentProject, true)) return;
    busyRef.current = true;
    setWriteState('loading');
    setWriteError(undefined);
    setNotice(undefined);
    const requestScope = scope;
    const projectVersion = versionOverrides.project ?? currentProject.version;
    try {
      const created = await discussionApi.createComment({
        projectId: project.id,
        ...(taskId === undefined ? {} : { taskId }),
        text,
        expectedVersion: projectVersion,
      });
      if (
        !sessionRef.current.current() ||
        requestScope !== scopeRef.current ||
        created.projectId !== project.id ||
        created.taskId !== taskId
      )
        return;
      setComments(rows => [...rows, created].sort((left, right) => left.createdAt.localeCompare(right.createdAt) || left.id - right.id));
      setVersionOverrides({});
      setWriteState('ready');
      setDraftText('');
      if (accountId !== undefined) draftState.delete(accountId, 'discussion-comment', draftKey);
      setNotice(undefined);
      onChanged?.();
    } catch (error) {
      if (!sessionRef.current.current() || requestScope !== scopeRef.current) return;
      failWrite(error, { kind: 'create', draft: activeDraft });
    } finally {
      busyRef.current = false;
    }
  };

  const saveEdit = async (comment: CommentDTO) => {
    if (busyRef.current || issue) return;
    const text = activeEditText.trim();
    if (!text) {
      setWriteError('textRequired');
      return;
    }
    if (text.length > 10000) {
      setWriteError('tooLong');
      return;
    }
    if (!commentPermissions(role, accountId, currentProject, comment).edit) return;
    busyRef.current = true;
    setWriteState('loading');
    setWriteError(undefined);
    setNotice(undefined);
    const requestScope = scope;
    const expectedVersion = versionOverrides[String(comment.id)] ?? comment.version;
    try {
      const updated = await discussionApi.updateComment(comment.id, { text, expectedVersion });
      if (
        !sessionRef.current.current() ||
        requestScope !== scopeRef.current ||
        updated.projectId !== project.id ||
        updated.taskId !== taskId
      )
        return;
      setComments(rows => rows.map(row => (row.id === updated.id ? updated : row)));
      setVersionOverrides(previous => {
        const copy = { ...previous };
        delete copy[String(comment.id)];
        return copy;
      });
      setEditingId(undefined);
      setEditText('');
      setWriteState('ready');
      onChanged?.();
    } catch (error) {
      if (!sessionRef.current.current() || requestScope !== scopeRef.current) return;
      failWrite(error, { kind: 'update', commentId: comment.id, draft: activeEditText });
    } finally {
      busyRef.current = false;
    }
  };

  const deleteComment = async (comment: CommentDTO) => {
    if (busyRef.current || issue || !commentPermissions(role, accountId, currentProject, comment).delete) return;
    busyRef.current = true;
    setWriteState('loading');
    setWriteError(undefined);
    setNotice(undefined);
    setConfirmDeleteId(undefined);
    const requestScope = scope;
    const expectedVersion = versionOverrides[String(comment.id)] ?? comment.version;
    try {
      await discussionApi.deleteComment(comment.id, expectedVersion);
      if (!sessionRef.current.current() || requestScope !== scopeRef.current) return;
      setComments(rows => rows.filter(row => row.id !== comment.id));
      setVersionOverrides(previous => {
        const copy = { ...previous };
        delete copy[String(comment.id)];
        return copy;
      });
      setWriteState('ready');
      onChanged?.();
    } catch (error) {
      if (!sessionRef.current.current() || requestScope !== scopeRef.current) return;
      failWrite(error, { kind: 'delete', commentId: comment.id });
    } finally {
      busyRef.current = false;
    }
  };

  const canPost = canCreateComment(role, accountId, currentProject, visible && visibleState === 'ready');
  const heading = taskId === undefined ? 'projectDiscussion' : 'taskDiscussion';
  const refreshLabel = issue?.missing ? 'dismiss' : issue?.refreshed ? (issue.state === 'conflict' ? 'rebase' : 'allowRetry') : 'refresh';

  return (
    <section className="cf-discussion-thread" aria-labelledby={`cf-discussion-heading-${taskId ?? 'project'}`}>
      <header className="cf-discussion-heading-row">
        <div className="cf-discussion-index" aria-hidden="true">
          <CfIcon name="message" size={20} />
        </div>
        <div>
          <h3 id={`cf-discussion-heading-${taskId ?? 'project'}`}>{discussionText(locale, heading)}</h3>
          <p>{discussionText(locale, 'commentsHint')}</p>
        </div>
      </header>
      <h4 className="cf-discussion-section-title">{discussionText(locale, 'commentsTitle')}</h4>

      <LocalState state={visibleState} locale={locale} retry={() => void load()} />

      {visible && visibleState === 'ready' && (
        <>
          {issue && (
            <div className="cf-discussion-issue" role="alert">
              <p>{discussionText(locale, issue.state)}</p>
              {issue.missing && <p>{discussionText(locale, issue.kind === 'delete' ? 'deleteObserved' : 'missingComment')}</p>}
              <button
                type="button"
                onClick={issue.refreshed ? reconcileIssue : () => void refreshIssue()}
                disabled={writeState === 'loading'}
              >
                {discussionText(locale, refreshLabel)}
              </button>
            </div>
          )}
          {activeRecoveredDraft && (
            <div className="cf-discussion-recovered">
              <label htmlFor={`cf-comment-recovered-${taskId ?? 'project'}`}>{discussionText(locale, 'recoveredDraft')}</label>
              <textarea id={`cf-comment-recovered-${taskId ?? 'project'}`} value={activeRecoveredDraft} readOnly />
              <button
                type="button"
                disabled={writeState === 'loading'}
                onClick={() => {
                  setRecoveredDraft('');
                  if (accountId !== undefined) draftState.delete(accountId, 'discussion-recovered-comment', draftKey);
                }}
              >
                {discussionText(locale, 'dismissDraft')}
              </button>
            </div>
          )}
          {notice && (
            <p className="cf-discussion-notice" role="status">
              {discussionText(locale, notice)}
            </p>
          )}
          {writeError && (
            <p className="cf-discussion-error" role="alert">
              {discussionText(locale, writeError)}
            </p>
          )}
          {writeState === 'error' && !writeError && (
            <p className="cf-discussion-error" role="alert">
              {discussionText(locale, 'error')}
            </p>
          )}

          {visibleComments.length ? (
            <ol className="cf-discussion-list">
              {visibleComments.map(comment => {
                const permissions = commentPermissions(role, accountId, currentProject, comment);
                const editing = editingId === comment.id;
                return (
                  <li className="cf-discussion-item" key={comment.id}>
                    <div className="cf-discussion-item-meta">
                      <strong>{actorName(comment.author) || `#${comment.author.id}`}</strong>
                      <time dateTime={comment.createdAt}>{dateTimeLabel(comment.createdAt, locale)}</time>
                      {comment.updatedAt !== comment.createdAt && (
                        <span>
                          {discussionText(locale, 'updated')}: {dateTimeLabel(comment.updatedAt, locale)}
                        </span>
                      )}
                    </div>
                    {editing ? (
                      <div className="cf-discussion-edit">
                        <label htmlFor={`cf-comment-edit-${comment.id}`}>{discussionText(locale, 'edit')}</label>
                        <textarea
                          id={`cf-comment-edit-${comment.id}`}
                          maxLength={10000}
                          value={activeEditText}
                          disabled={writeState === 'loading' || Boolean(issue)}
                          onChange={event => {
                            setWriteOwner(accountId);
                            setEditText(event.target.value);
                          }}
                        />
                        <div className="cf-discussion-actions">
                          <button
                            type="button"
                            className="cf-discussion-primary"
                            disabled={writeState === 'loading' || Boolean(issue)}
                            onClick={() => void saveEdit(comment)}
                          >
                            {discussionText(locale, 'save')}
                          </button>
                          <button
                            type="button"
                            disabled={writeState === 'loading'}
                            onClick={() => {
                              setEditingId(undefined);
                              setEditText('');
                            }}
                          >
                            {discussionText(locale, 'cancel')}
                          </button>
                        </div>
                      </div>
                    ) : (
                      <p className="cf-discussion-text">{comment.text}</p>
                    )}
                    {(permissions.edit || permissions.delete) && !editing && (
                      <div className="cf-discussion-actions">
                        {permissions.edit && (
                          <button type="button" disabled={writeState === 'loading' || Boolean(issue)} onClick={() => startEdit(comment)}>
                            {discussionText(locale, 'edit')}
                          </button>
                        )}
                        {permissions.delete && (
                          <button
                            type="button"
                            className="cf-discussion-danger"
                            disabled={writeState === 'loading' || Boolean(issue)}
                            onClick={() => setConfirmDeleteId(comment.id)}
                          >
                            {discussionText(locale, 'delete')}
                          </button>
                        )}
                      </div>
                    )}
                    {confirmDeleteId === comment.id && (
                      <div className="cf-discussion-confirm" role="group" aria-label={discussionText(locale, 'confirmDelete')}>
                        <p>{discussionText(locale, 'confirmDelete')}</p>
                        <div className="cf-discussion-actions">
                          <button
                            type="button"
                            className="cf-discussion-danger"
                            disabled={writeState === 'loading' || Boolean(issue)}
                            onClick={() => void deleteComment(comment)}
                          >
                            {discussionText(locale, 'confirm')}
                          </button>
                          <button type="button" disabled={writeState === 'loading'} onClick={() => setConfirmDeleteId(undefined)}>
                            {discussionText(locale, 'cancel')}
                          </button>
                        </div>
                      </div>
                    )}
                  </li>
                );
              })}
            </ol>
          ) : (
            <p className="cf-discussion-empty">{discussionText(locale, 'noComments')}</p>
          )}

          {canPost && (
            <form className="cf-discussion-compose" onSubmit={submitComment} noValidate>
              <label htmlFor={`cf-comment-compose-${taskId ?? 'project'}`}>{discussionText(locale, 'writeComment')}</label>
              <textarea
                id={`cf-comment-compose-${taskId ?? 'project'}`}
                maxLength={10000}
                value={activeDraft}
                disabled={writeState === 'loading' || Boolean(issue)}
                onChange={event => {
                  setNotice(undefined);
                  setWriteError(undefined);
                  rememberDraft(event.target.value);
                }}
              />
              <div className="cf-discussion-form-footer">
                <span>{activeDraft.length}/10,000</span>
                {activeDraft && (
                  <button type="button" disabled={writeState === 'loading' || Boolean(issue)} onClick={discardDraft}>
                    {discussionText(locale, 'cancel')}
                  </button>
                )}
                <button
                  className="cf-discussion-primary"
                  type="submit"
                  disabled={writeState === 'loading' || Boolean(issue) || !activeDraft.trim()}
                >
                  {discussionText(locale, 'addComment')}
                </button>
              </div>
            </form>
          )}
          {!canPost && role !== 'ADMIN' && currentProject.status === 'COMPLETED' && (
            <p className="cf-discussion-readonly">{discussionText(locale, 'readOnly')}</p>
          )}
        </>
      )}
    </section>
  );
};

const FeedbackAndFlag = ({ project, onChanged }: { project: ProjectDTO; onChanged: () => void }) => {
  const { accountId, role: selectedRole, locale } = useIdentity();
  const role = selectedRole ?? 'ADMIN';
  const session = useTeamSession(accountId, project.id);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const scope = `${accountId ?? 'anonymous'}:${locale}:${project.id}`;
  const scopeRef = useRef(scope);
  scopeRef.current = scope;
  const controllerRef = useRef<AbortController | undefined>(undefined);
  const reconcileControllerRef = useRef<AbortController | undefined>(undefined);
  const epochRef = useRef(0);
  const busyRef = useRef(false);
  const [rows, setRows] = useState<MentorFeedbackDTO[]>([]);
  const [readState, setReadState] = useState<RequestState>('loading');
  const [loadedScope, setLoadedScope] = useState('');
  const [freshProject, setFreshProject] = useState<ProjectDTO>();
  const [feedbackText, setFeedbackText] = useState('');
  const [flagReason, setFlagReason] = useState('');
  const [writeState, setWriteState] = useState<RequestState>('ready');
  const [feedbackError, setFeedbackError] = useState<DiscussionCopyKey>();
  const [flagError, setFlagError] = useState<DiscussionCopyKey>();
  const [feedbackIssue, setFeedbackIssue] = useState<FeedbackIssue>();
  const [flagIssue, setFlagIssue] = useState<FlagIssue>();
  const [notice, setNotice] = useState<DiscussionCopyKey>();
  const [owner, setOwner] = useState(accountId);
  const feedbackDraftKey = String(project.id);
  const flagDraftKey = String(project.id);
  const visible = loadedScope === scope;
  const visibleRows = visible && readState === 'ready' ? rows : [];
  const visibleState = visible ? readState : 'loading';
  const activeFeedbackText = owner === accountId ? feedbackText : '';
  const activeFlagReason = owner === accountId ? flagReason : '';
  const authoritativeProject = freshProject?.id === project.id && freshProject.version > project.version ? freshProject : project;

  const load = useCallback(
    async (preserve = false): Promise<{ feedback?: MentorFeedbackDTO[]; project?: ProjectDTO }> => {
      const requestScope = scope;
      const epoch = ++epochRef.current;
      controllerRef.current?.abort();
      const controller = new AbortController();
      controllerRef.current = controller;
      const current = sessionRef.current.capture();
      if (!preserve) {
        setRows([]);
        setFreshProject(undefined);
        setLoadedScope('');
        setReadState('loading');
      }
      try {
        const [feedbackRows, fresh] = await Promise.all([
          discussionApi.feedback(project.id, controller.signal),
          discussionApi.project(project.id, controller.signal),
        ]);
        if (!current() || epoch !== epochRef.current || requestScope !== scopeRef.current) return {};
        if (fresh.id !== project.id || feedbackRows.some(row => row.projectId !== project.id)) {
          setRows([]);
          setFreshProject(undefined);
          setLoadedScope(requestScope);
          setReadState('denied');
          if (accountId !== undefined) {
            draftState.delete(accountId, 'discussion-feedback', feedbackDraftKey);
            draftState.delete(accountId, 'discussion-problem-flag', flagDraftKey);
          }
          return {};
        }
        setRows(feedbackRows);
        setFreshProject(fresh);
        setLoadedScope(requestScope);
        setReadState('ready');
        return { feedback: feedbackRows, project: fresh };
      } catch (error) {
        if (!current() || epoch !== epochRef.current || requestScope !== scopeRef.current) return {};
        const next = requestState(error);
        if (next === 'denied' || next === 'expired') {
          setRows([]);
          setFreshProject(undefined);
          setFeedbackIssue(undefined);
          setFlagIssue(undefined);
          if (accountId !== undefined) {
            draftState.delete(accountId, 'discussion-feedback', feedbackDraftKey);
            draftState.delete(accountId, 'discussion-problem-flag', flagDraftKey);
          }
        }
        setLoadedScope(requestScope);
        setReadState(next);
        return {};
      }
    },
    [project.id, scope],
  );

  useEffect(() => {
    void load();
    return () => {
      epochRef.current += 1;
      controllerRef.current?.abort();
      reconcileControllerRef.current?.abort();
    };
  }, [load]);

  useEffect(() => {
    setOwner(accountId);
    const savedFeedback =
      accountId === undefined
        ? undefined
        : (draftState.get(accountId, 'discussion-feedback', feedbackDraftKey) as { text?: string } | undefined);
    const savedFlag =
      accountId === undefined
        ? undefined
        : (draftState.get(accountId, 'discussion-problem-flag', flagDraftKey) as { reason?: string } | undefined);
    setFeedbackText(savedFeedback?.text ?? '');
    setFlagReason(savedFlag?.reason ?? '');
    setWriteState('ready');
    setFeedbackError(undefined);
    setFlagError(undefined);
    setFeedbackIssue(undefined);
    setFlagIssue(undefined);
    setNotice(undefined);
  }, [accountId, feedbackDraftKey, flagDraftKey, scope]);

  useEffect(() => {
    if (project.status === 'COMPLETED') {
      setFeedbackText('');
      setFlagReason('');
      if (accountId !== undefined) {
        draftState.delete(accountId, 'discussion-feedback', feedbackDraftKey);
        draftState.delete(accountId, 'discussion-problem-flag', flagDraftKey);
      }
    }
  }, [accountId, feedbackDraftKey, flagDraftKey, project.status]);

  const clearDenied = (next: RequestState) => {
    setWriteState(next);
    if (next === 'denied' || next === 'expired') {
      setRows([]);
      setFreshProject(undefined);
      setLoadedScope(scope);
      setReadState(next);
      setFeedbackIssue(undefined);
      setFlagIssue(undefined);
      setFeedbackText('');
      setFlagReason('');
      setFeedbackError(undefined);
      setFlagError(undefined);
      if (accountId !== undefined) {
        draftState.delete(accountId, 'discussion-feedback', feedbackDraftKey);
        draftState.delete(accountId, 'discussion-problem-flag', flagDraftKey);
      }
    }
  };

  const submitFeedback = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busyRef.current || feedbackIssue || visibleState !== 'ready') return;
    const text = activeFeedbackText.trim();
    if (!text) {
      setFeedbackError('textRequired');
      return;
    }
    if (text.length > 10000) {
      setFeedbackError('tooLong');
      return;
    }
    if (!canCreateFeedback(role, accountId, authoritativeProject)) return;
    busyRef.current = true;
    setWriteState('loading');
    setFeedbackError(undefined);
    setNotice(undefined);
    const requestScope = scope;
    try {
      const created = await discussionApi.createFeedback(project.id, { text });
      if (!sessionRef.current.current() || requestScope !== scopeRef.current || created.projectId !== project.id) return;
      setRows(previous => [...previous, created].sort((a, b) => a.createdAt.localeCompare(b.createdAt) || a.id - b.id));
      setFeedbackText('');
      if (accountId !== undefined) draftState.delete(accountId, 'discussion-feedback', feedbackDraftKey);
      setWriteState('ready');
      onChanged();
    } catch (error) {
      if (!sessionRef.current.current() || requestScope !== scopeRef.current) return;
      const next = requestState(error, true);
      setWriteState(next);
      if (next === 'conflict' || next === 'unknown') setFeedbackIssue({ state: next, refreshed: false });
      else if (next === 'error')
        setFeedbackError((error as { response?: { status?: number } })?.response?.status === 400 ? 'validation' : 'error');
      else clearDenied(next);
    } finally {
      busyRef.current = false;
    }
  };

  const reconcileFeedback = async () => {
    if (!feedbackIssue || busyRef.current) return;
    busyRef.current = true;
    setWriteState('loading');
    const current = sessionRef.current.current();
    const requestScope = scope;
    reconcileControllerRef.current?.abort();
    const controller = new AbortController();
    reconcileControllerRef.current = controller;
    try {
      const [feedbackRows, fresh] = await Promise.all([
        discussionApi.feedback(project.id, controller.signal),
        discussionApi.project(project.id, controller.signal),
      ]);
      if (!current() || requestScope !== scopeRef.current || fresh.id !== project.id) return;
      if (feedbackRows.some(row => row.projectId !== project.id)) {
        setRows([]);
        setFreshProject(undefined);
        setReadState('denied');
        setLoadedScope(requestScope);
        setFeedbackIssue(undefined);
        return;
      }
      setRows(feedbackRows);
      setFreshProject(fresh);
      setReadState('ready');
      setLoadedScope(requestScope);
      setFeedbackIssue({ ...feedbackIssue, refreshed: true });
      setWriteState(feedbackIssue.state);
      setNotice('refreshed');
    } catch (error) {
      if (!current() || requestScope !== scopeRef.current) return;
      clearDenied(requestState(error));
    } finally {
      busyRef.current = false;
    }
  };

  const proceedFeedback = () => {
    if (!feedbackIssue?.refreshed) return;
    setFeedbackIssue(undefined);
    setWriteState('ready');
    setNotice('refreshed');
  };

  const mutateFlag = async (flagged: boolean) => {
    if (busyRef.current || flagIssue || !canManageProblemFlag(role, accountId, authoritativeProject)) return;
    const reason = activeFlagReason.trim();
    if (flagged && !reason) {
      setFlagError('reasonRequired');
      return;
    }
    if (reason.length > 10000) {
      setFlagError('tooLong');
      return;
    }
    busyRef.current = true;
    setWriteState('loading');
    setFlagError(undefined);
    setNotice(undefined);
    const requestScope = scope;
    try {
      const updated = await discussionApi.problemFlag(project.id, {
        flagged,
        ...(flagged ? { reason } : {}),
        expectedVersion: authoritativeProject.version,
      });
      if (!sessionRef.current.current() || requestScope !== scopeRef.current || updated.id !== project.id) return;
      setFreshProject(updated);
      setFlagReason('');
      if (accountId !== undefined) draftState.delete(accountId, 'discussion-problem-flag', flagDraftKey);
      setWriteState('ready');
      onChanged();
    } catch (error) {
      if (!sessionRef.current.current() || requestScope !== scopeRef.current) return;
      const next = requestState(error, true);
      setWriteState(next);
      if (next === 'conflict' || next === 'unknown') setFlagIssue({ state: next, refreshed: false });
      else if (next === 'error')
        setFlagError((error as { response?: { status?: number } })?.response?.status === 400 ? 'validation' : 'error');
      else clearDenied(next);
    } finally {
      busyRef.current = false;
    }
  };

  const reconcileFlag = async () => {
    if (!flagIssue || busyRef.current) return;
    busyRef.current = true;
    setWriteState('loading');
    const current = sessionRef.current.current();
    const requestScope = scope;
    reconcileControllerRef.current?.abort();
    const controller = new AbortController();
    reconcileControllerRef.current = controller;
    try {
      const fresh = await discussionApi.project(project.id, controller.signal);
      if (!current() || requestScope !== scopeRef.current || fresh.id !== project.id) return;
      setFreshProject(fresh);
      setFlagIssue({ ...flagIssue, refreshed: true });
      setWriteState(flagIssue.state);
      setNotice('refreshed');
    } catch (error) {
      if (!current() || requestScope !== scopeRef.current) return;
      clearDenied(requestState(error));
    } finally {
      busyRef.current = false;
    }
  };

  const proceedFlag = () => {
    if (!flagIssue?.refreshed) return;
    setFlagIssue(undefined);
    setWriteState('ready');
    setNotice('refreshed');
  };

  const canFeedback = canCreateFeedback(role, accountId, authoritativeProject) && visible && visibleState === 'ready';
  const canFlag = canManageProblemFlag(role, accountId, authoritativeProject) && visible && visibleState === 'ready';
  const issueLabel = (state: 'unknown' | 'conflict') => discussionText(locale, state);

  return (
    <div className="cf-discussion-extras">
      <section className="cf-discussion-panel" aria-labelledby="cf-feedback-heading">
        <header className="cf-discussion-heading-row">
          <div className="cf-discussion-index" aria-hidden="true">
            <CfIcon name="review" size={20} />
          </div>
          <div>
            <h3 id="cf-feedback-heading">{discussionText(locale, 'feedbackTitle')}</h3>
            <p>{discussionText(locale, 'feedbackHint')}</p>
          </div>
        </header>
        <LocalState state={visibleState} locale={locale} retry={() => void load()} />
        {visible && visibleState === 'ready' && (
          <>
            {notice && (
              <p className="cf-discussion-notice" role="status">
                {discussionText(locale, notice)}
              </p>
            )}
            {feedbackIssue && (
              <div className="cf-discussion-issue" role="alert">
                <p>{issueLabel(feedbackIssue.state)}</p>
                <button
                  type="button"
                  onClick={feedbackIssue.refreshed ? proceedFeedback : () => void reconcileFeedback()}
                  disabled={writeState === 'loading'}
                >
                  {discussionText(locale, feedbackIssue.refreshed ? 'allowRetry' : 'refresh')}
                </button>
              </div>
            )}
            {feedbackError && (
              <p className="cf-discussion-error" role="alert">
                {discussionText(locale, feedbackError)}
              </p>
            )}
            {visibleRows.length ? (
              <ol className="cf-feedback-list">
                {visibleRows.map(row => (
                  <li key={row.id}>
                    <div className="cf-discussion-item-meta">
                      <strong>{actorName(row.mentor) || `#${row.mentor.id}`}</strong>
                      <span>
                        {discussionText(locale, 'feedbackAt')}: <time dateTime={row.createdAt}>{dateTimeLabel(row.createdAt, locale)}</time>
                      </span>
                    </div>
                    <p className="cf-discussion-text">{row.text}</p>
                  </li>
                ))}
              </ol>
            ) : (
              <p className="cf-discussion-empty">{discussionText(locale, 'noFeedback')}</p>
            )}

            {canFeedback && (
              <form className="cf-discussion-compose" onSubmit={submitFeedback} noValidate>
                <label htmlFor="cf-feedback-compose">{discussionText(locale, 'writeFeedback')}</label>
                <textarea
                  id="cf-feedback-compose"
                  maxLength={10000}
                  value={activeFeedbackText}
                  disabled={writeState === 'loading' || Boolean(feedbackIssue)}
                  onChange={event => {
                    setOwner(accountId);
                    setFeedbackText(event.target.value);
                    setFeedbackError(undefined);
                    if (accountId !== undefined)
                      draftState.set(accountId, 'discussion-feedback', feedbackDraftKey, { text: event.target.value });
                  }}
                />
                <div className="cf-discussion-form-footer">
                  <span>{activeFeedbackText.length}/10,000</span>
                  {activeFeedbackText && (
                    <button
                      type="button"
                      disabled={writeState === 'loading' || Boolean(feedbackIssue)}
                      onClick={() => {
                        setFeedbackText('');
                        if (accountId !== undefined) draftState.delete(accountId, 'discussion-feedback', feedbackDraftKey);
                      }}
                    >
                      {discussionText(locale, 'cancel')}
                    </button>
                  )}
                  <button
                    className="cf-discussion-primary"
                    type="submit"
                    disabled={writeState === 'loading' || Boolean(feedbackIssue) || !activeFeedbackText.trim()}
                  >
                    {discussionText(locale, 'addFeedback')}
                  </button>
                </div>
              </form>
            )}
          </>
        )}
      </section>

      <section className="cf-discussion-panel cf-problem-panel" aria-labelledby="cf-problem-heading">
        <header className="cf-discussion-heading-row">
          <div className="cf-discussion-index" aria-hidden="true">
            <CfIcon name="flag" size={20} />
          </div>
          <div>
            <h3 id="cf-problem-heading">{discussionText(locale, 'problemTitle')}</h3>
            {authoritativeProject.problemFlag && <p>{discussionText(locale, 'problemActive')}</p>}
          </div>
        </header>
        {visible && visibleState === 'ready' && authoritativeProject.problemFlag && (
          <div className="cf-problem-fact">
            {authoritativeProject.problemReason && <p className="cf-discussion-text">{authoritativeProject.problemReason}</p>}
            {authoritativeProject.problemByUserId !== undefined && (
              <p>
                {discussionText(locale, 'flagAuthor')}: #{authoritativeProject.problemByUserId}
              </p>
            )}
            {authoritativeProject.problemAt && (
              <p>
                {discussionText(locale, 'flagAt')}:{' '}
                <time dateTime={authoritativeProject.problemAt}>{dateTimeLabel(authoritativeProject.problemAt, locale)}</time>
              </p>
            )}
          </div>
        )}
        {visible && visibleState === 'ready' && flagIssue && (
          <div className="cf-discussion-issue" role="alert">
            <p>{issueLabel(flagIssue.state)}</p>
            <button
              type="button"
              onClick={flagIssue.refreshed ? proceedFlag : () => void reconcileFlag()}
              disabled={writeState === 'loading'}
            >
              {discussionText(locale, flagIssue.refreshed ? 'allowRetry' : 'refresh')}
            </button>
          </div>
        )}
        {visible && visibleState === 'ready' && canFlag && (
          <div className="cf-problem-controls">
            {authoritativeProject.problemFlag ? (
              <>
                <p className="cf-discussion-footnote">{discussionText(locale, 'clearFlagNote')}</p>
                <button
                  type="button"
                  className="cf-discussion-danger"
                  disabled={writeState === 'loading' || Boolean(flagIssue)}
                  onClick={() => void mutateFlag(false)}
                >
                  {discussionText(locale, 'clearProblem')}
                </button>
              </>
            ) : (
              <>
                <label htmlFor="cf-problem-reason">{discussionText(locale, 'reason')}</label>
                <textarea
                  id="cf-problem-reason"
                  maxLength={10000}
                  value={activeFlagReason}
                  disabled={writeState === 'loading' || Boolean(flagIssue)}
                  onChange={event => {
                    setOwner(accountId);
                    setFlagReason(event.target.value);
                    setFlagError(undefined);
                    if (accountId !== undefined)
                      draftState.set(accountId, 'discussion-problem-flag', flagDraftKey, { reason: event.target.value });
                  }}
                />
                <div className="cf-discussion-form-footer">
                  <span>{activeFlagReason.length}/10,000</span>
                  {activeFlagReason && (
                    <button
                      type="button"
                      disabled={writeState === 'loading' || Boolean(flagIssue)}
                      onClick={() => {
                        setFlagReason('');
                        if (accountId !== undefined) draftState.delete(accountId, 'discussion-problem-flag', flagDraftKey);
                      }}
                    >
                      {discussionText(locale, 'cancel')}
                    </button>
                  )}
                  <button
                    type="button"
                    className="cf-discussion-primary"
                    disabled={writeState === 'loading' || Boolean(flagIssue) || !activeFlagReason.trim()}
                    onClick={() => void mutateFlag(true)}
                  >
                    {discussionText(locale, 'flagProblem')}
                  </button>
                </div>
              </>
            )}
          </div>
        )}
        {visible && visibleState === 'ready' && flagError && (
          <p className="cf-discussion-error" role="alert">
            {discussionText(locale, flagError)}
          </p>
        )}
        {visible && visibleState === 'ready' && writeState === 'error' && !feedbackError && !flagError && (
          <p className="cf-discussion-error" role="alert">
            {discussionText(locale, 'error')}
          </p>
        )}
      </section>
    </div>
  );
};

export const DiscussionTab = ({ project, onChanged }: { project: ProjectDTO; onChanged: () => void }) => {
  return (
    <div className="cf-discussion-tab">
      <Thread key={`project:${project.id}`} project={project} onChanged={onChanged} />
      <FeedbackAndFlag key={`extras:${project.id}`} project={project} onChanged={onChanged} />
    </div>
  );
};

export const TaskDiscussion = ({ project, taskId, onChanged }: ThreadProps & { taskId: number }) => (
  <Thread key={`task:${project.id}:${taskId}`} project={project} taskId={taskId} onChanged={onChanged} />
);
