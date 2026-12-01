import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useInRouterContext } from 'react-router';
import axios from 'axios';
import { useAppSelector } from 'app/config/store';
import type {
  AccountDTO,
  EvaluationDTO,
  EvaluationRequest,
  Locale,
  ProjectDTO,
  ReasonedProjectActionRequest,
} from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from '../projects/project-api';
import { TeamContributionPanel } from '../projects/team-contribution-panel';
import { MentorAiBriefCard } from '../assistant/mentor-ai-brief-card';

type ScoreField = 'ideaScore' | 'implementationScore' | 'taskScore' | 'technicalScore' | 'presentationScore';
type EvaluationField = ScoreField | 'feedback' | 'reason';
type EvaluationDraft = Record<ScoreField, string>;
type FormMode = 'none' | 'accept' | 'return';

const scoreFields: { key: ScoreField; label: MessageKey; maximum: number }[] = [
  { key: 'ideaScore', label: 'evaluationIdeaScore', maximum: 15 },
  { key: 'implementationScore', label: 'evaluationImplementationScore', maximum: 30 },
  { key: 'taskScore', label: 'evaluationTaskScore', maximum: 20 },
  { key: 'technicalScore', label: 'evaluationTechnicalScore', maximum: 20 },
  { key: 'presentationScore', label: 'evaluationPresentationScore', maximum: 15 },
];

const emptyDraft = (): EvaluationDraft => ({
  ideaScore: '',
  implementationScore: '',
  taskScore: '',
  technicalScore: '',
  presentationScore: '',
});

const fieldErrorKey: Record<EvaluationField, MessageKey> = {
  ideaScore: 'evaluationInvalidScore',
  implementationScore: 'evaluationInvalidScore',
  taskScore: 'evaluationInvalidScore',
  technicalScore: 'evaluationInvalidScore',
  presentationScore: 'evaluationInvalidScore',
  feedback: 'evaluationInvalidFeedback',
  reason: 'evaluationInvalidReason',
};

const serverStatus = (error: unknown): number | undefined => {
  if (!axios.isAxiosError(error)) return undefined;
  return error.response?.status;
};

const serverFieldErrors = (error: unknown): Partial<Record<EvaluationField, MessageKey>> => {
  if (!axios.isAxiosError(error) || error.response?.status !== 400) return {};
  const data = error.response.data as { fieldErrors?: { field?: string }[] } | undefined;
  const knownFields: EvaluationField[] = [
    'ideaScore',
    'implementationScore',
    'taskScore',
    'technicalScore',
    'presentationScore',
    'feedback',
    'reason',
  ];
  const result: Partial<Record<EvaluationField, MessageKey>> = {};
  for (const item of data?.fieldErrors ?? []) {
    if (item.field && knownFields.includes(item.field as EvaluationField)) {
      const field = item.field as EvaluationField;
      result[field] = fieldErrorKey[field];
    }
  }
  return result;
};

const parseScore = (raw: string, maximum: number): number | undefined => {
  if (!/^\d+$/.test(raw)) return undefined;
  const value = Number(raw);
  return Number.isSafeInteger(value) && value <= maximum ? value : undefined;
};

const loadSnapshot = async (projectId: number, signal: AbortSignal, checkEvaluation: boolean) => {
  const currentProject = await projectApi.detail(projectId, signal);
  let evaluation: EvaluationDTO | undefined;
  if (currentProject.status === 'COMPLETED' || checkEvaluation) {
    try {
      evaluation = await projectApi.evaluation(projectId, signal);
      if (evaluation.projectId !== projectId || currentProject.status !== 'COMPLETED') {
        throw new Error('Evaluation and project status do not match.');
      }
    } catch (error) {
      const isMissingPendingEvaluation = serverStatus(error) === 404 && currentProject.status !== 'COMPLETED';
      if (!isMissingPendingEvaluation) throw error;
    }
  }
  return { currentProject, evaluation };
};

const readCurrentAccount = async (signal: AbortSignal): Promise<AccountDTO> =>
  (await axios.get<AccountDTO>('api/account', { signal })).data;

export const EvaluationTab = ({ project, onChanged }: { project: ProjectDTO; onChanged: () => void }) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const ownerKey = `${accountId}:${role}:${project.id}`;
  const pageKey = `${ownerKey}:${project.status}:${project.version}:${project.mentorId ?? ''}`;
  const [loadedKey, setLoadedKey] = useState('');
  const [currentProject, setCurrentProject] = useState<ProjectDTO>();
  const [evaluation, setEvaluation] = useState<EvaluationDTO>();
  const [currentRole, setCurrentRole] = useState<AccountDTO['role']>(role);
  const [readState, setReadState] = useState<State>('loading');
  const [retryGeneration, setRetryGeneration] = useState(0);
  const draftContextRef = useRef({ ownerKey, status: project.status, mentorId: project.mentorId });
  const [scores, setScores] = useState<EvaluationDraft>(emptyDraft);
  const [feedback, setFeedback] = useState('');
  const [reason, setReason] = useState('');
  const [formMode, setFormMode] = useState<FormMode>('none');
  const [writeState, setWriteState] = useState<State>('ready');
  const [needsReconcile, setNeedsReconcile] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<EvaluationField, MessageKey>>>({});
  const [noticeKey, setNoticeKey] = useState<MessageKey>();
  const [busy, setBusy] = useState(false);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const busyRef = useRef(false);

  const scoreValues = useMemo(() => {
    const entries = scoreFields.map(field => [field.key, parseScore(scores[field.key], field.maximum)] as const);
    return Object.fromEntries(entries) as Partial<Record<ScoreField, number>>;
  }, [scores]);
  const allScoresValid = scoreFields.every(field => scoreValues[field.key] !== undefined);
  const preliminaryTotal = allScoresValid ? scoreFields.reduce((total, field) => total + (scoreValues[field.key] ?? 0), 0) : undefined;
  const feedbackValid = feedback.trim().length >= 1 && feedback.trim().length <= 10000;
  const reasonValid = reason.trim().length >= 1 && reason.trim().length <= 10000;
  const isLoaded = loadedKey === pageKey;
  const visibleProject = isLoaded ? currentProject : undefined;
  const visibleEvaluation = isLoaded ? evaluation : undefined;
  const ownsDraft =
    draftContextRef.current.ownerKey === ownerKey &&
    draftContextRef.current.status === project.status &&
    draftContextRef.current.mentorId === project.mentorId;
  const canReview =
    currentRole === 'MENTOR' &&
    accountId !== undefined &&
    visibleProject?.status === 'REVIEW' &&
    visibleProject.mentorId === accountId &&
    !visibleEvaluation;
  const localeText = (key: MessageKey) => message(locale, key);
  const inRouter = useInRouterContext();

  useEffect(() => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const isCurrent = session.capture();
    setLoadedKey('');
    setCurrentProject(undefined);
    setEvaluation(undefined);
    setCurrentRole(role);
    setReadState('loading');
    setWriteState('ready');
    setNeedsReconcile(false);
    setFieldErrors({});
    setNoticeKey(undefined);
    busyRef.current = false;
    setBusy(false);
    if (
      draftContextRef.current.ownerKey !== ownerKey ||
      draftContextRef.current.status !== project.status ||
      draftContextRef.current.mentorId !== project.mentorId
    ) {
      draftContextRef.current = { ownerKey, status: project.status, mentorId: project.mentorId };
      setScores(emptyDraft());
      setFeedback('');
      setReason('');
      setFormMode('none');
    }

    void Promise.all([loadSnapshot(project.id, controller.signal, false), readCurrentAccount(controller.signal)]).then(
      ([snapshot, currentAccount]) => {
        if (!isCurrent() || controller.signal.aborted) return;
        if (currentAccount.id !== accountId) {
          setReadState('denied');
          setLoadedKey(pageKey);
          return;
        }
        setCurrentProject(snapshot.currentProject);
        setEvaluation(snapshot.evaluation);
        setCurrentRole(currentAccount.role);
        setReadState('ready');
        setLoadedKey(pageKey);
      },
      error => {
        if (!isCurrent() || controller.signal.aborted) return;
        setCurrentProject(undefined);
        setEvaluation(undefined);
        setReadState(requestState(error));
        setLoadedKey(pageKey);
      },
    );
    return () => controller.abort();
  }, [accountId, role, project.id, project.status, project.version, project.mentorId, retryGeneration]);

  useEffect(() => () => abortRef.current?.abort(), [accountId, project.id]);

  const updateScore = (field: ScoreField, value: string) => {
    setScores(previous => ({ ...previous, [field]: value }));
    setFieldErrors(previous => ({ ...previous, [field]: undefined }));
    setNoticeKey(undefined);
  };

  const applySnapshot = (
    snapshot: { currentProject: ProjectDTO; evaluation?: EvaluationDTO },
    verifiedRole: AccountDTO['role'],
    notice?: MessageKey,
  ) => {
    setCurrentProject(snapshot.currentProject);
    setEvaluation(snapshot.evaluation);
    setCurrentRole(verifiedRole);
    setReadState('ready');
    setLoadedKey(pageKey);
    setNeedsReconcile(false);
    setWriteState('ready');
    if (snapshot.currentProject.status !== 'REVIEW' || snapshot.currentProject.mentorId !== accountId || verifiedRole !== 'MENTOR') {
      setFormMode('none');
      setScores(emptyDraft());
      setFeedback('');
      setReason('');
      draftContextRef.current = {
        ownerKey,
        status: snapshot.currentProject.status,
        mentorId: snapshot.currentProject.mentorId,
      };
    }
    setNoticeKey(notice);
    onChanged();
  };

  const reconcile = async () => {
    if (busyRef.current || !isLoaded) return;
    busyRef.current = true;
    setBusy(true);
    setWriteState('loading');
    const isCurrent = session.current();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      const [snapshot, currentAccount] = await Promise.all([
        loadSnapshot(project.id, controller.signal, true),
        readCurrentAccount(controller.signal),
      ]);
      if (!isCurrent() || controller.signal.aborted) return;
      if (currentAccount.id !== accountId) {
        setCurrentProject(undefined);
        setEvaluation(undefined);
        setReadState('denied');
        setLoadedKey(pageKey);
        setFormMode('none');
        setNoticeKey(undefined);
        return;
      }
      const canContinue =
        currentAccount.role === 'MENTOR' && snapshot.currentProject.status === 'REVIEW' && snapshot.currentProject.mentorId === accountId;
      applySnapshot(snapshot, currentAccount.role, canContinue ? 'evaluationReconciled' : undefined);
    } catch (error) {
      if (!isCurrent() || controller.signal.aborted) return;
      setCurrentProject(undefined);
      setEvaluation(undefined);
      setReadState(requestState(error));
      setWriteState(requestState(error));
      setNeedsReconcile(true);
      setNoticeKey('evaluationReconcileReadError');
    } finally {
      if (isCurrent()) {
        busyRef.current = false;
        setBusy(false);
      }
    }
  };

  const reconcileUnknown = async (signal: AbortSignal, isCurrent: () => boolean) => {
    try {
      const [snapshot, currentAccount] = await Promise.all([loadSnapshot(project.id, signal, true), readCurrentAccount(signal)]);
      if (!isCurrent() || signal.aborted) return;
      if (currentAccount.id !== accountId) {
        setCurrentProject(undefined);
        setEvaluation(undefined);
        setReadState('denied');
        setLoadedKey(pageKey);
        setFormMode('none');
        setNoticeKey(undefined);
        return;
      }
      const canContinue =
        currentAccount.role === 'MENTOR' && snapshot.currentProject.status === 'REVIEW' && snapshot.currentProject.mentorId === accountId;
      applySnapshot(snapshot, currentAccount.role, canContinue ? 'evaluationUnknownPending' : 'evaluationUnknownResolved');
    } catch (error) {
      if (!isCurrent() || signal.aborted) return;
      setCurrentProject(undefined);
      setEvaluation(undefined);
      setReadState(requestState(error));
      setWriteState(requestState(error));
      setNeedsReconcile(true);
      setNoticeKey('evaluationReconcileReadError');
    }
  };

  const startReviewAction = async (kind: 'accept' | 'return') => {
    if (!canReview || !visibleProject || busyRef.current || needsReconcile || !ownsDraft) return;
    setFieldErrors({});
    setNoticeKey(undefined);

    if (kind === 'accept' && (!allScoresValid || !feedbackValid)) {
      const errors: Partial<Record<EvaluationField, MessageKey>> = {};
      scoreFields.forEach(field => {
        if (scoreValues[field.key] === undefined) errors[field.key] = fieldErrorKey[field.key];
      });
      if (!feedbackValid) errors.feedback = fieldErrorKey.feedback;
      setFieldErrors(errors);
      return;
    }
    if (kind === 'return' && !reasonValid) {
      setFieldErrors({ reason: fieldErrorKey.reason });
      return;
    }

    busyRef.current = true;
    setBusy(true);
    setWriteState('loading');
    const isCurrent = session.current();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;

    try {
      const [latest, latestAccount] = await Promise.all([
        projectApi.detail(project.id, controller.signal),
        readCurrentAccount(controller.signal),
      ]);
      if (!isCurrent() || controller.signal.aborted) return;
      if (latestAccount.id !== accountId) {
        setCurrentProject(undefined);
        setEvaluation(undefined);
        setReadState('denied');
        setLoadedKey(pageKey);
        setFormMode('none');
        setNoticeKey(undefined);
        return;
      }
      setCurrentRole(latestAccount.role);
      if (latestAccount.role !== 'MENTOR' || latest.status !== 'REVIEW' || latest.mentorId !== accountId) {
        const snapshot = await loadSnapshot(project.id, controller.signal, true);
        if (!isCurrent() || controller.signal.aborted) return;
        applySnapshot(snapshot, latestAccount.role);
        return;
      }
      if (latest.version !== visibleProject.version) {
        setNeedsReconcile(true);
        setWriteState('conflict');
        setNoticeKey('evaluationConflict');
        return;
      }

      try {
        if (kind === 'return') {
          const request: ReasonedProjectActionRequest = { expectedVersion: latest.version, reason: reason.trim() };
          const returned = await projectApi.returnForChanges(project.id, request, controller.signal);
          if (!isCurrent() || controller.signal.aborted) return;
          setCurrentProject(returned);
          setEvaluation(undefined);
          setFormMode('none');
          setReadState('ready');
          setWriteState('ready');
          setNeedsReconcile(false);
          setNoticeKey('evaluationReturned');
          onChanged();
        } else {
          const request: EvaluationRequest = {
            ideaScore: scoreValues.ideaScore!,
            implementationScore: scoreValues.implementationScore!,
            taskScore: scoreValues.taskScore!,
            technicalScore: scoreValues.technicalScore!,
            presentationScore: scoreValues.presentationScore!,
            feedback: feedback.trim(),
            expectedVersion: latest.version,
          };
          const accepted = await projectApi.acceptAndEvaluate(project.id, request, controller.signal);
          if (!isCurrent() || controller.signal.aborted) return;
          if (accepted.projectId !== project.id) throw new Error('The evaluation response belongs to another project.');
          setEvaluation(accepted);
          setFormMode('none');
          setReadState('ready');
          setWriteState('ready');
          setNeedsReconcile(false);
          setNoticeKey(undefined);
          onChanged();
        }
      } catch (error) {
        if (!isCurrent() || controller.signal.aborted) return;
        const status = serverStatus(error);
        if (status === 400) {
          const nextFieldErrors = serverFieldErrors(error);
          setFieldErrors(nextFieldErrors);
          setWriteState('ready');
          setNoticeKey(
            Object.keys(nextFieldErrors).length ? undefined : kind === 'accept' ? 'evaluationSaveError' : 'evaluationReturnError',
          );
        } else if (status === 409) {
          setNeedsReconcile(true);
          setWriteState('conflict');
          setNoticeKey('evaluationConflict');
        } else if (status === 401 || status === 403 || status === 404) {
          setCurrentProject(undefined);
          setEvaluation(undefined);
          setReadState(requestState(error));
          setWriteState(requestState(error));
          setFormMode('none');
          setNoticeKey(undefined);
        } else if (requestState(error, true) === 'unknown') {
          setNeedsReconcile(true);
          setWriteState('unknown');
          setNoticeKey('evaluationUnknown');
          await reconcileUnknown(controller.signal, isCurrent);
        } else {
          setWriteState('error');
          setNoticeKey(kind === 'accept' ? 'evaluationSaveError' : 'evaluationReturnError');
        }
      }
    } catch (error) {
      if (!isCurrent() || controller.signal.aborted) return;
      setCurrentProject(undefined);
      setEvaluation(undefined);
      setReadState(requestState(error));
      setLoadedKey(pageKey);
      setFormMode('none');
      setWriteState(requestState(error));
      setNoticeKey('evaluationReadError');
    } finally {
      if (isCurrent()) {
        busyRef.current = false;
        setBusy(false);
      }
    }
  };

  const renderFieldError = (field: EvaluationField) =>
    fieldErrors[field] && (
      <span id={`cf-evaluation-${field}-error`} className="cf-evaluation-field-error">
        {localeText(fieldErrors[field]!)}
      </span>
    );

  return (
    <section className="cf-evaluation" aria-labelledby="cf-evaluation-title">
      <div className="cf-evaluation-head">
        <h2 id="cf-evaluation-title">{localeText('evaluationTitle')}</h2>
        {inRouter ? (
          <Link className="cf-secondary" to={`/projects/${project.id}/defense-sheet`}>
            {localeText('defenseSheetOpen')}
          </Link>
        ) : (
          <a className="cf-secondary" href={`/projects/${project.id}/defense-sheet`}>
            {localeText('defenseSheetOpen')}
          </a>
        )}
      </div>
      {!isLoaded || readState === 'loading' ? (
        <RequestState state="loading" />
      ) : readState !== 'ready' ? (
        <div className="cf-evaluation-read-error">
          <p role="alert">{localeText('evaluationReadError')}</p>
          <RequestState state={readState} retry={() => setRetryGeneration(value => value + 1)} />
        </div>
      ) : visibleProject && visibleEvaluation ? (
        <EvaluationResult evaluation={visibleEvaluation} locale={locale} />
      ) : visibleProject ? (
        <>
          {visibleProject.status === 'COMPLETED' ? (
            <p role="alert">{localeText('evaluationReadError')}</p>
          ) : (
            <p className="cf-evaluation-pending">{localeText('evaluationPending')}</p>
          )}
          {visibleProject.status === 'REVIEW' && !canReview && <p role="status">{localeText('evaluationActionUnavailable')}</p>}
          {canReview && ownsDraft && (
            <section className="cf-evaluation-actions" aria-label={localeText('evaluationActions')}>
              {formMode === 'none' && (
                <div className="cf-evaluation-action-buttons">
                  <button type="button" disabled={busy || needsReconcile} onClick={() => setFormMode('return')}>
                    {localeText('evaluationReturn')}
                  </button>
                  <button type="button" disabled={busy || needsReconcile} onClick={() => setFormMode('accept')}>
                    {localeText('evaluationAccept')}
                  </button>
                </div>
              )}
              {formMode === 'accept' && (
                <form
                  className="cf-evaluation-form"
                  onSubmit={event => {
                    event.preventDefault();
                    void startReviewAction('accept');
                  }}
                >
                  <fieldset disabled={busy || needsReconcile}>
                    <legend>{localeText('evaluationRubric')}</legend>
                    <div className="cf-evaluation-rubric">
                      {scoreFields.map(field => {
                        const errorId = `cf-evaluation-${field.key}-error`;
                        const taskNoteId = 'cf-evaluation-task-score-note';
                        const describedBy = [
                          fieldErrors[field.key] ? errorId : undefined,
                          field.key === 'taskScore' ? taskNoteId : undefined,
                        ]
                          .filter(Boolean)
                          .join(' ');
                        return (
                          <div key={field.key} className="cf-evaluation-score-field">
                            <label htmlFor={`cf-evaluation-${field.key}`}>
                              <span>{localeText(field.label)}</span>
                              <input
                                id={`cf-evaluation-${field.key}`}
                                type="number"
                                inputMode="numeric"
                                min={0}
                                max={field.maximum}
                                step={1}
                                required
                                value={ownsDraft ? scores[field.key] : ''}
                                aria-invalid={
                                  Boolean(fieldErrors[field.key]) || (scores[field.key] !== '' && scoreValues[field.key] === undefined)
                                }
                                aria-describedby={describedBy || undefined}
                                onChange={event => updateScore(field.key, event.target.value)}
                              />
                            </label>
                            {renderFieldError(field.key)}
                            {field.key === 'taskScore' && <small id={taskNoteId}>{localeText('evaluationTaskScoreNote')}</small>}
                          </div>
                        );
                      })}
                    </div>
                    <div className="cf-evaluation-feedback">
                      <label htmlFor="cf-evaluation-feedback">{localeText('evaluationFeedback')}</label>
                      <textarea
                        id="cf-evaluation-feedback"
                        required
                        maxLength={10000}
                        rows={5}
                        value={ownsDraft ? feedback : ''}
                        aria-invalid={Boolean(fieldErrors.feedback)}
                        aria-describedby={[
                          fieldErrors.feedback ? 'cf-evaluation-feedback-error' : undefined,
                          'cf-evaluation-feedback-limit',
                        ]
                          .filter(Boolean)
                          .join(' ')}
                        onChange={event => {
                          setFeedback(event.target.value);
                          setFieldErrors(previous => ({ ...previous, feedback: undefined }));
                          setNoticeKey(undefined);
                        }}
                      />
                      {renderFieldError('feedback')}
                      <small id="cf-evaluation-feedback-limit">{localeText('evaluationFeedbackLimit')}</small>
                    </div>
                    {preliminaryTotal !== undefined && (
                      <div className="cf-evaluation-total cf-evaluation-total-preview" aria-live="polite">
                        <span>{localeText('evaluationPreliminaryTotal')}</span>
                        <output aria-label={localeText('evaluationPreliminaryTotal')}>{preliminaryTotal} / 100</output>
                      </div>
                    )}
                  </fieldset>
                  {noticeKey && <p role="alert">{localeText(noticeKey)}</p>}
                  <div className="cf-evaluation-action-buttons">
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        setFormMode('none');
                        setFieldErrors({});
                        setNoticeKey(undefined);
                      }}
                    >
                      {localeText('evaluationCancel')}
                    </button>
                    <button type="submit" disabled={busy || needsReconcile || !allScoresValid || !feedbackValid}>
                      {localeText('evaluationComplete')}
                    </button>
                  </div>
                </form>
              )}
              {formMode === 'return' && (
                <form
                  className="cf-evaluation-return-form"
                  onSubmit={event => {
                    event.preventDefault();
                    void startReviewAction('return');
                  }}
                >
                  <div className="cf-evaluation-feedback">
                    <label htmlFor="cf-evaluation-reason">{localeText('evaluationReturnReason')}</label>
                    <textarea
                      id="cf-evaluation-reason"
                      required
                      maxLength={10000}
                      rows={5}
                      value={ownsDraft ? reason : ''}
                      aria-invalid={Boolean(fieldErrors.reason)}
                      aria-describedby={fieldErrors.reason ? 'cf-evaluation-reason-error' : undefined}
                      onChange={event => {
                        setReason(event.target.value);
                        setFieldErrors(previous => ({ ...previous, reason: undefined }));
                        setNoticeKey(undefined);
                      }}
                    />
                    {renderFieldError('reason')}
                  </div>
                  {noticeKey && <p role="alert">{localeText(noticeKey)}</p>}
                  <div className="cf-evaluation-action-buttons">
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        setFormMode('none');
                        setFieldErrors({});
                        setNoticeKey(undefined);
                      }}
                    >
                      {localeText('evaluationCancel')}
                    </button>
                    <button type="submit" disabled={busy || needsReconcile || !reasonValid}>
                      {localeText('evaluationReturnConfirm')}
                    </button>
                  </div>
                </form>
              )}
              {noticeKey && formMode === 'none' && <p role="alert">{localeText(noticeKey)}</p>}
              {(needsReconcile || writeState === 'conflict' || writeState === 'unknown') && (
                <button type="button" className="cf-link-button" disabled={busy} onClick={() => void reconcile()}>
                  {localeText('evaluationReconcile')}
                </button>
              )}
              {writeState === 'loading' && <RequestState state="loading" />}
              {writeState === 'error' && !noticeKey && <RequestState state="error" />}
              {writeState === 'expired' && <RequestState state="expired" />}
            </section>
          )}
          {noticeKey && !canReview && <p role="status">{localeText(noticeKey)}</p>}
          {(currentRole === 'MENTOR' || currentRole === 'ADMIN' || currentRole === 'HEAD') && (
            <TeamContributionPanel projectId={project.id} role={currentRole} />
          )}
          {(currentRole === 'ADMIN' || (currentRole === 'MENTOR' && accountId !== undefined && project.mentorId === accountId)) && (
            <MentorAiBriefCard key={`${accountId}:${project.id}:${project.mentorId ?? ''}`} project={project} />
          )}
        </>
      ) : (
        <RequestState state="error" retry={() => setRetryGeneration(value => value + 1)} />
      )}
    </section>
  );
};

const EvaluationResult = ({ evaluation, locale }: { evaluation: EvaluationDTO; locale: Locale }) => {
  const mentorName = `${evaluation.mentor.firstName} ${evaluation.mentor.lastName}`.trim();
  return (
    <article className="cf-evaluation-result" aria-label={message(locale, 'evaluationSavedResult')}>
      <div className="cf-evaluation-total cf-evaluation-total-saved">
        <span>{message(locale, 'evaluationFinalTotal')}</span>
        <output>{evaluation.totalScore} / 100</output>
      </div>
      <dl className="cf-evaluation-scores">
        {scoreFields.map(field => (
          <div key={field.key}>
            <dt>{message(locale, field.label)}</dt>
            <dd>{evaluation[field.key]}</dd>
          </div>
        ))}
      </dl>
      <section className="cf-evaluation-saved-feedback" aria-labelledby="cf-evaluation-saved-feedback-heading">
        <h3 id="cf-evaluation-saved-feedback-heading">{message(locale, 'evaluationFeedback')}</h3>
        <p>{evaluation.feedback}</p>
      </section>
      <p className="cf-evaluation-author">
        <span>{mentorName}</span>
        <time dateTime={evaluation.createdAt}>
          {new Intl.DateTimeFormat(`${locale}-${locale === 'en' ? 'GB' : 'KZ'}`, { dateStyle: 'medium' }).format(
            new Date(evaluation.createdAt),
          )}
        </time>
      </p>
    </article>
  );
};
