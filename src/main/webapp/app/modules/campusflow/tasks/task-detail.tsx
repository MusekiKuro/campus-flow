import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { Locale, ProjectDTO, TaskDTO, TaskHistoryDTO, TaskStatus, UserSummaryDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { taskText, type TaskCopyKey } from './task-copy';
import { canDeleteTask, canEditTaskFields, taskActionsFor } from './task-policy';
import { taskApi, type TaskAction } from './task-api';
import { formatDate, formatLocalDate } from '../shared/locale';
import { taskFieldErrors, taskFormFrom, validateTaskForm, TaskFormFields, type TaskFormErrors, type TaskFormValues } from './task-form';
import { AttachmentPanel } from '../attachments';
import { TaskDiscussion } from '../discussion';
import { useModalFocus } from '../shared/use-modal-focus';

type UncertainWrite = {
  kind: 'update' | 'action' | 'delete';
  expectedVersion: number;
  wanted?: TaskFormValues;
  action?: TaskAction;
  fromStatus?: TaskStatus;
  toStatus?: TaskStatus;
  attemptedAt: number;
};

const personName = (person?: UserSummaryDTO): string => (person ? `${person.firstName} ${person.lastName}`.trim() : '');
const matchesForm = (task: TaskDTO, wanted: TaskFormValues): boolean =>
  task.title === wanted.title.trim() &&
  task.description === wanted.description.trim() &&
  task.assignee.id === Number(wanted.assigneeId) &&
  task.priority === wanted.priority &&
  task.deadline === wanted.deadline;
const actionLabels: Record<TaskAction, TaskCopyKey> = {
  start: 'startWork',
  'submit-review': 'submitReview',
  approve: 'approveTask',
  return: 'returnForRework',
  reopen: 'reopenTask',
};

export const TaskDetail = ({
  project,
  task: initialTask,
  canWrite,
  canWriteAttachments = false,
  isLeader,
  participants,
  onClose,
  onChanged,
}: {
  project: ProjectDTO;
  task: TaskDTO;
  canWrite: boolean;
  canWriteAttachments?: boolean;
  isLeader: boolean;
  participants: UserSummaryDTO[];
  onClose: () => void;
  onChanged: () => void;
}) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const abortRef = useRef<AbortController | undefined>(undefined);
  const detailKey = `${accountId}:${project.id}:${initialTask.id}`;
  const draftKey = `${project.id}:${initialTask.id}`;
  const [task, setTask] = useState<TaskDTO>();
  const [historyRows, setHistoryRows] = useState<TaskHistoryDTO[]>([]);
  const [readState, setReadState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [editing, setEditing] = useState(false);
  const [values, setValues] = useState<TaskFormValues>(taskFormFrom(initialTask));
  const [expectedVersion, setExpectedVersion] = useState(initialTask.version);
  const [fieldErrors, setFieldErrors] = useState<TaskFormErrors>({});
  const [conflictTask, setConflictTask] = useState<TaskDTO>();
  const [writeState, setWriteState] = useState<State>('ready');
  const [writeNotice, setWriteNotice] = useState<TaskCopyKey>();
  const [uncertain, setUncertain] = useState<UncertainWrite | undefined>(() =>
    accountId ? (draftState.get(accountId, 'task-write-uncertain', draftKey) as UncertainWrite | undefined) : undefined,
  );
  const [reasonAction, setReasonAction] = useState<'return' | 'reopen'>();
  const [reason, setReason] = useState('');
  const [deleteConfirm, setDeleteConfirm] = useState(false);
  const [storedOwner, setStoredOwner] = useState(accountId);
  const busyRef = useRef(false);

  const visibleState: State = loadedKey === detailKey ? readState : 'loading';
  const visibleTask = loadedKey === detailKey && readState === 'ready' ? task : undefined;
  const currentValues = storedOwner === accountId ? values : taskFormFrom(initialTask);
  const currentReason = storedOwner === accountId ? reason : '';
  const deleteDialogFocus = useModalFocus(Boolean(deleteConfirm && visibleTask), () => setDeleteConfirm(false), writeState === 'loading');

  const rememberUncertain = (operation?: UncertainWrite) => {
    setUncertain(operation);
    if (!accountId) return;
    if (operation) draftState.set(accountId, 'task-write-uncertain', draftKey, operation);
    else draftState.delete(accountId, 'task-write-uncertain', draftKey);
  };
  const applyWriteFailure = (next: State) => {
    setWriteState(next);
    if (next === 'denied' || next === 'expired') {
      setTask(undefined);
      setHistoryRows([]);
      setLoadedKey(detailKey);
      setReadState(next);
    }
  };

  const load = useCallback(async (): Promise<TaskDTO | undefined> => {
    const current = sessionRef.current.capture();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setReadState('loading');
    try {
      const [freshTask, freshHistory] = await Promise.all([
        taskApi.get(initialTask.id, controller.signal),
        taskApi.history(initialTask.id, controller.signal),
      ]);
      if (!current()) return undefined;
      if (freshTask.projectId !== project.id || freshTask.id !== initialTask.id) {
        setTask(undefined);
        setHistoryRows([]);
        setLoadedKey(detailKey);
        setReadState('denied');
        return undefined;
      }
      setTask(freshTask);
      setHistoryRows(freshHistory);
      setLoadedKey(detailKey);
      setReadState('ready');
      return freshTask;
    } catch (error) {
      if (!current()) return undefined;
      setTask(undefined);
      setHistoryRows([]);
      setLoadedKey(detailKey);
      setReadState(requestState(error));
      return undefined;
    }
  }, [detailKey, initialTask.id, project.id]);

  useEffect(() => {
    setDeleteConfirm(false);
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  useEffect(() => () => abortRef.current?.abort(), [accountId, project.id, initialTask.id]);

  useEffect(() => {
    if (!task || task.id !== initialTask.id || task.projectId !== project.id) return;
    const saved = accountId
      ? (draftState.get(accountId, 'task-edit', draftKey) as
          (Partial<TaskFormValues> & { editing?: boolean; expectedVersion?: number }) | undefined)
      : undefined;
    const savedReason = accountId
      ? (draftState.get(accountId, 'task-reason', draftKey) as { action?: 'return' | 'reopen'; reason?: string } | undefined)
      : undefined;
    setValues({ ...taskFormFrom(task), ...saved });
    setExpectedVersion(saved?.expectedVersion ?? task.version);
    setEditing(saved?.editing === true);
    setReasonAction(savedReason?.action);
    setReason(savedReason?.reason || '');
    setStoredOwner(accountId);
    if (task.version > (saved?.expectedVersion ?? task.version)) setConflictTask(task);
  }, [accountId, draftKey, initialTask.id, project.id, task]);

  const changeValues = (next: TaskFormValues) => {
    setValues(next);
    setStoredOwner(accountId);
    setFieldErrors({});
    if (accountId) draftState.set(accountId, 'task-edit', draftKey, { ...next, editing: true, expectedVersion });
  };

  const edit = () => {
    if (!visibleTask || uncertain) return;
    const saved = accountId
      ? (draftState.get(accountId, 'task-edit', draftKey) as (Partial<TaskFormValues> & { expectedVersion?: number }) | undefined)
      : undefined;
    const startValues = saved ? { ...taskFormFrom(visibleTask), ...saved } : taskFormFrom(visibleTask);
    const baseVersion = saved?.expectedVersion ?? visibleTask.version;
    setValues(startValues);
    setExpectedVersion(baseVersion);
    setStoredOwner(accountId);
    setEditing(true);
    setFieldErrors({});
    if (accountId) draftState.set(accountId, 'task-edit', draftKey, { ...startValues, editing: true, expectedVersion: baseVersion });
  };

  const cancelEdit = () => {
    if (uncertain || !visibleTask) return;
    setEditing(false);
    setValues(taskFormFrom(visibleTask));
    setExpectedVersion(visibleTask.version);
    setFieldErrors({});
    setConflictTask(undefined);
    setWriteState('ready');
    if (accountId) draftState.delete(accountId, 'task-edit', draftKey);
  };

  const loadServerValues = () => {
    if (!conflictTask) return;
    const fresh = taskFormFrom(conflictTask);
    setValues(fresh);
    setExpectedVersion(conflictTask.version);
    setFieldErrors({});
    setConflictTask(undefined);
    setWriteState('ready');
    setStoredOwner(accountId);
    if (accountId) draftState.set(accountId, 'task-edit', draftKey, { ...fresh, editing: true, expectedVersion: conflictTask.version });
  };

  const saveEdit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!visibleTask || !canEditTaskFields(project, visibleTask, canWrite) || busyRef.current || uncertain || conflictTask) return;
    const validation = validateTaskForm(currentValues, participants, project.deadline);
    setFieldErrors(validation);
    if (Object.keys(validation).length) {
      setWriteState('error');
      return;
    }
    const wanted = { ...currentValues, title: currentValues.title.trim(), description: currentValues.description.trim() };
    const before = taskFormFrom(visibleTask);
    const fieldsChanged =
      wanted.title !== before.title ||
      wanted.description !== before.description ||
      wanted.priority !== before.priority ||
      wanted.deadline !== before.deadline;
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    const current = sessionRef.current.current();
    try {
      const updated = !fieldsChanged
        ? await taskApi.assign(visibleTask.id, Number(wanted.assigneeId), expectedVersion)
        : await taskApi.update(visibleTask.id, {
            title: wanted.title,
            description: wanted.description,
            assigneeId: Number(wanted.assigneeId),
            priority: wanted.priority,
            deadline: wanted.deadline,
            expectedVersion,
          });
      if (!current()) return;
      setTask(updated);
      setValues(taskFormFrom(updated));
      setExpectedVersion(updated.version);
      setEditing(false);
      setConflictTask(undefined);
      setWriteState('ready');
      setWriteNotice('taskUpdated');
      if (accountId) draftState.delete(accountId, 'task-edit', draftKey);
      onChanged();
      await load();
    } catch (error) {
      if (!current()) return;
      const next = requestState(error, true);
      setFieldErrors(taskFieldErrors(error));
      applyWriteFailure(next);
      if (next === 'conflict') {
        const latest = await load();
        if (current() && latest) setConflictTask(latest);
      } else if (next === 'unknown') {
        const operation: UncertainWrite = { kind: 'update', expectedVersion, wanted, attemptedAt: Date.now() };
        rememberUncertain(operation);
        await reconcile(operation, true);
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  const matchesOperation = (latest: TaskDTO, operation: UncertainWrite): boolean =>
    operation.kind === 'update' &&
    latest.version > operation.expectedVersion &&
    Boolean(operation.wanted && matchesForm(latest, operation.wanted));

  const reconcile = async (operation = uncertain, force = false) => {
    if (!operation || (busyRef.current && !force)) return;
    const current = sessionRef.current.current();
    sessionRef.current.invalidateReads();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setWriteState('loading');
    try {
      if (operation.kind === 'delete') {
        const first = await taskApi.list(project.id, 0, {}, controller.signal, 'id,asc', 100);
        if (!current()) return;
        const taskExists = (data: { content: TaskDTO[] }) => data.content.some(row => row.id === initialTask.id);
        let found = taskExists(first);
        for (let currentPage = 1; !found && currentPage < first.totalPages; currentPage += 1) {
          const nextPage = await taskApi.list(project.id, currentPage, {}, controller.signal, 'id,asc', 100);
          if (!current()) return;
          found = taskExists(nextPage);
        }
        if (!found) {
          rememberUncertain(undefined);
          setWriteState('ready');
          setWriteNotice('taskDeleted');
          onChanged();
          onClose();
        } else {
          const latest = await load();
          if (!current()) return;
          if (latest && latest.version === operation.expectedVersion) {
            rememberUncertain(undefined);
            setWriteState('error');
          } else {
            setWriteState('unknown');
          }
        }
        return;
      }

      const [latest, rows] = await Promise.all([
        taskApi.get(initialTask.id, controller.signal),
        taskApi.history(initialTask.id, controller.signal),
      ]);
      if (!current()) return;
      setTask(latest);
      setHistoryRows(rows);
      setLoadedKey(detailKey);
      setReadState('ready');
      if (matchesOperation(latest, operation)) {
        rememberUncertain(undefined);
        setEditing(false);
        setConflictTask(undefined);
        setValues(taskFormFrom(latest));
        setExpectedVersion(latest.version);
        setWriteState('ready');
        setWriteNotice('taskUpdated');
        if (accountId) draftState.delete(accountId, 'task-edit', draftKey);
        onChanged();
      } else if (operation.kind === 'action') {
        const applied = rows.some(
          row =>
            row.eventType === 'STATUS_CHANGED' &&
            row.actor.id === accountId &&
            row.previousStatus === operation.fromStatus &&
            row.newStatus === operation.toStatus &&
            Date.parse(row.occurredAt) >= operation.attemptedAt - 1000,
        );
        if (applied) {
          rememberUncertain(undefined);
          setWriteState('ready');
          setWriteNotice('taskActionSaved');
          onChanged();
        } else if (latest.version === operation.expectedVersion) {
          rememberUncertain(undefined);
          setWriteState('error');
        } else {
          rememberUncertain(operation);
          setWriteState('unknown');
        }
      } else if (latest.version === operation.expectedVersion) {
        rememberUncertain(undefined);
        setWriteState('error');
      } else {
        rememberUncertain(operation);
        setWriteState('unknown');
      }
    } catch (error) {
      if (!current()) return;
      const failure = requestState(error);
      if (failure === 'denied' || failure === 'expired') {
        setTask(undefined);
        setHistoryRows([]);
        setLoadedKey(detailKey);
        setReadState(failure);
      }
      setWriteState('unknown');
    }
  };

  const reconcileRef = useRef(reconcile);
  reconcileRef.current = reconcile;
  useEffect(() => {
    if (visibleState === 'ready' && uncertain) void reconcileRef.current(uncertain);
  }, [visibleState, loadedKey, uncertain]);

  const performAction = async (action: TaskAction, actionReason?: string) => {
    if (
      !visibleTask ||
      !canWrite ||
      !taskActionsFor(project, visibleTask, accountId, isLeader).includes(action) ||
      busyRef.current ||
      uncertain
    )
      return;
    if ((action === 'return' || action === 'reopen') && !actionReason?.trim()) {
      setWriteState('error');
      return;
    }
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    const current = sessionRef.current.current();
    const attemptedAt = Date.now();
    const wantedStatus: Record<TaskAction, TaskStatus> = {
      start: 'IN_PROGRESS',
      'submit-review': 'REVIEW',
      approve: 'DONE',
      return: 'IN_PROGRESS',
      reopen: 'IN_PROGRESS',
    };
    try {
      const request =
        action === 'return' || action === 'reopen'
          ? { expectedVersion: visibleTask.version, reason: actionReason!.trim() }
          : { expectedVersion: visibleTask.version };
      const updated = await taskApi.action(visibleTask.id, action, request);
      if (!current()) return;
      setTask(updated);
      setWriteState('ready');
      setWriteNotice('taskActionSaved');
      setReasonAction(undefined);
      setReason('');
      if (accountId) draftState.delete(accountId, 'task-reason', draftKey);
      await load();
      onChanged();
    } catch (error) {
      if (!current()) return;
      const next = requestState(error, true);
      applyWriteFailure(next);
      if (next === 'conflict') {
        const latest = await load();
        if (current() && latest) setConflictTask(latest);
      } else if (next === 'unknown') {
        const operation: UncertainWrite = {
          kind: 'action',
          action,
          fromStatus: visibleTask.status,
          toStatus: wantedStatus[action],
          expectedVersion: visibleTask.version,
          attemptedAt,
        };
        rememberUncertain(operation);
        await reconcile(operation, true);
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  const deleteTask = async () => {
    if (!visibleTask || !canDeleteTask(project, visibleTask, canWrite, isLeader, accountId) || busyRef.current || uncertain) return;
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    const current = sessionRef.current.current();
    try {
      await taskApi.remove(visibleTask.id, visibleTask.version);
      if (!current()) return;
      setDeleteConfirm(false);
      setWriteState('ready');
      setWriteNotice('taskDeleted');
      onChanged();
      onClose();
    } catch (error) {
      if (!current()) return;
      const next = requestState(error, true);
      setDeleteConfirm(false);
      applyWriteFailure(next);
      if (next === 'conflict') {
        const latest = await load();
        if (current() && latest) setConflictTask(latest);
      } else if (next === 'unknown') {
        const operation: UncertainWrite = { kind: 'delete', expectedVersion: visibleTask.version, attemptedAt: Date.now() };
        rememberUncertain(operation);
        await reconcile(operation, true);
      }
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  const requestReason = (action: 'return' | 'reopen') => {
    const saved = accountId
      ? (draftState.get(accountId, 'task-reason', draftKey) as { action?: 'return' | 'reopen'; reason?: string } | undefined)
      : undefined;
    const value = saved?.action === action ? saved.reason || '' : '';
    setReasonAction(action);
    setReason(value);
    setStoredOwner(accountId);
  };
  const changeReason = (next: string) => {
    setReason(next);
    setStoredOwner(accountId);
    if (accountId && reasonAction) draftState.set(accountId, 'task-reason', draftKey, { action: reasonAction, reason: next });
  };
  const cancelReason = () => {
    setReasonAction(undefined);
    setReason('');
    setWriteState('ready');
    if (accountId) draftState.delete(accountId, 'task-reason', draftKey);
  };

  const findPerson = (id?: number) => participants.find(person => person.id === id);
  const formatEvent = (row: TaskHistoryDTO): string => {
    if (row.eventType === 'STATUS_CHANGED' && row.previousStatus && row.newStatus) {
      return taskText(locale, 'eventSTATUS_CHANGED', {
        from: taskText(locale, `status${row.previousStatus}`),
        to: taskText(locale, `status${row.newStatus}`),
      });
    }
    return taskText(locale, `event${row.eventType}` as TaskCopyKey);
  };

  return (
    <section className="cf-task-detail" aria-labelledby="cf-task-detail-heading">
      <header className="cf-task-detail-head">
        <button type="button" className="cf-task-back" onClick={onClose}>
          {taskText(locale, 'closeDetails')}
        </button>
        <p className="cf-task-detail-project">
          {taskText(locale, 'project')}: {project.title}
        </p>
        {visibleTask && (
          <>
            <h2 id="cf-task-detail-heading">{visibleTask.title}</h2>
            <p className={`cf-task-status cf-task-status-${visibleTask.status.toLowerCase()}`}>
              {taskText(locale, `status${visibleTask.status}`)}
            </p>
          </>
        )}
      </header>

      <RequestState state={visibleState} retry={() => void load()} />
      {(writeState === 'unknown' || writeState === 'conflict') && visibleState === 'ready' && (
        <div className={`cf-task-write-message cf-task-write-${writeState}`} role="alert">
          <p>{taskText(locale, writeState === 'unknown' ? 'unknownWrite' : 'conflictDetails')}</p>
          {conflictTask && writeState === 'conflict' && <p>{taskText(locale, 'serverVersion', { title: conflictTask.title })}</p>}
          {writeState === 'unknown' && (
            <button type="button" onClick={() => void reconcile()}>
              {taskText(locale, 'reconcile')}
            </button>
          )}
          {writeState === 'conflict' && editing && conflictTask && (
            <button type="button" onClick={loadServerValues}>
              {taskText(locale, 'useServerValues')}
            </button>
          )}
        </div>
      )}
      {uncertain && visibleState === 'denied' && <p role="alert">{taskText(locale, 'unknownWrite')}</p>}

      {visibleTask && visibleState === 'ready' && (
        <>
          {(!visibleTask.assignee?.id || !visibleTask.deadline) && (
            <div className="cf-task-data-error" role="alert">
              <p>{taskText(locale, 'taskDataInvalid')}</p>
              <button type="button" onClick={() => void load()}>
                {taskText(locale, 'reconcile')}
              </button>
            </div>
          )}

          {!editing ? (
            <div className="cf-task-detail-body">
              <dl className="cf-task-facts">
                <div>
                  <dt>{taskText(locale, 'assignee')}</dt>
                  <dd>{personName(visibleTask.assignee)}</dd>
                </div>
                <div>
                  <dt>{taskText(locale, 'createdBy')}</dt>
                  <dd>{personName(findPerson(visibleTask.createdByUserId)) || `#${visibleTask.createdByUserId}`}</dd>
                </div>
                <div>
                  <dt>{taskText(locale, 'priority')}</dt>
                  <dd>{taskText(locale, `priority${visibleTask.priority}`)}</dd>
                </div>
                <div>
                  <dt>{taskText(locale, 'dueDate')}</dt>
                  <dd>
                    <time dateTime={visibleTask.deadline}>{formatLocalDate(visibleTask.deadline, locale)}</time>
                    {visibleTask.overdue && <span className="cf-task-overdue">{taskText(locale, 'overdue')}</span>}
                  </dd>
                </div>
              </dl>
              <p className="cf-task-description">{visibleTask.description || '—'}</p>

              <div className="cf-task-actions" aria-label={taskText(locale, 'taskDetails')}>
                {canEditTaskFields(project, visibleTask, canWrite) && (
                  <button type="button" className="cf-task-secondary" disabled={Boolean(uncertain)} onClick={edit}>
                    {taskText(locale, 'editTask')}
                  </button>
                )}
                {canWrite &&
                  taskActionsFor(project, visibleTask, accountId, isLeader).map(action => (
                    <button
                      key={action}
                      type="button"
                      className={action === 'approve' ? 'cf-task-primary' : 'cf-task-secondary'}
                      disabled={Boolean(uncertain) || writeState === 'loading'}
                      onClick={() => (action === 'return' || action === 'reopen' ? requestReason(action) : void performAction(action))}
                    >
                      {taskText(locale, actionLabels[action])}
                    </button>
                  ))}
                {canDeleteTask(project, visibleTask, canWrite, isLeader, accountId) && (
                  <button
                    ref={deleteDialogFocus.triggerRef}
                    type="button"
                    className="cf-task-danger"
                    disabled={Boolean(uncertain) || writeState === 'loading'}
                    onClick={() => setDeleteConfirm(true)}
                  >
                    {taskText(locale, 'deleteTask')}
                  </button>
                )}
              </div>

              {reasonAction && (
                <form
                  className="cf-task-reason-form"
                  onSubmit={event => {
                    event.preventDefault();
                    if (currentReason.trim()) void performAction(reasonAction, currentReason);
                    else setWriteState('error');
                  }}
                >
                  <label htmlFor="cf-task-reason">{taskText(locale, 'reason')}</label>
                  <textarea
                    id="cf-task-reason"
                    value={currentReason}
                    maxLength={10000}
                    required
                    disabled={writeState === 'loading'}
                    onChange={event => changeReason(event.target.value)}
                  />
                  {writeState === 'error' && !currentReason.trim() && (
                    <p className="cf-task-field-error" role="alert">
                      {taskText(locale, 'reasonRequired')}
                    </p>
                  )}
                  <div className="cf-task-form-actions">
                    <button type="submit" className="cf-task-primary" disabled={writeState === 'loading' || Boolean(uncertain)}>
                      {taskText(locale, actionLabels[reasonAction])}
                    </button>
                    <button
                      type="button"
                      className="cf-task-secondary"
                      disabled={writeState === 'loading' || Boolean(uncertain)}
                      onClick={cancelReason}
                    >
                      {taskText(locale, 'cancel')}
                    </button>
                  </div>
                </form>
              )}

              {writeNotice && (
                <p className="cf-task-success" role="status">
                  {taskText(locale, writeNotice)}
                </p>
              )}
              {writeState === 'error' && <RequestState state="error" />}
              {['denied', 'expired'].includes(writeState) && <RequestState state={writeState} />}

              <section className="cf-task-history" aria-labelledby="cf-task-history-heading">
                <h3 id="cf-task-history-heading">{taskText(locale, 'taskHistory')}</h3>
                {historyRows.length ? (
                  <ol>
                    {historyRows.map(row => (
                      <li key={row.id}>
                        <div className="cf-task-history-row">
                          <strong>{personName(row.actor)}</strong>
                          <span>{formatEvent(row)}</span>
                          <time dateTime={row.occurredAt}>{formatDate(row.occurredAt, locale)}</time>
                        </div>
                        {row.eventType === 'ASSIGNED' && Boolean(row.newAssigneeId) && (
                          <p>
                            {taskText(locale, 'assignee')}: {personName(findPerson(row.newAssigneeId)) || `#${row.newAssigneeId}`}
                          </p>
                        )}
                        {row.reason && <p className="cf-task-history-reason">{row.reason}</p>}
                      </li>
                    ))}
                  </ol>
                ) : (
                  <p>{taskText(locale, 'noHistory')}</p>
                )}
              </section>
            </div>
          ) : (
            <section className="cf-task-editor" aria-labelledby="cf-task-edit-heading">
              <h3 id="cf-task-edit-heading">{taskText(locale, 'editTask')}</h3>
              <form onSubmit={saveEdit} noValidate>
                <TaskFormFields
                  locale={locale}
                  values={currentValues}
                  participants={participants}
                  errors={fieldErrors}
                  disabled={writeState === 'loading' || Boolean(uncertain)}
                  onChange={changeValues}
                />
                {writeState === 'error' && Object.keys(fieldErrors).length === 0 && <p role="alert">{taskText(locale, 'fieldInvalid')}</p>}
                {conflictTask && (
                  <div className="cf-task-conflict-preview" role="status">
                    <p>{taskText(locale, 'serverVersion', { title: conflictTask.title })}</p>
                    <button type="button" onClick={loadServerValues}>
                      {taskText(locale, 'useServerValues')}
                    </button>
                  </div>
                )}
                {uncertain && (
                  <div className="cf-task-unknown" role="alert">
                    <p>{taskText(locale, 'unknownWrite')}</p>
                    <button type="button" onClick={() => void reconcile()}>
                      {taskText(locale, 'reconcile')}
                    </button>
                  </div>
                )}
                <div className="cf-task-form-actions">
                  <button
                    type="submit"
                    className="cf-task-primary"
                    disabled={writeState === 'loading' || Boolean(uncertain) || Boolean(conflictTask)}
                  >
                    {taskText(locale, 'saveTask')}
                  </button>
                  <button
                    type="button"
                    className="cf-task-secondary"
                    disabled={writeState === 'loading' || Boolean(uncertain)}
                    onClick={cancelEdit}
                  >
                    {taskText(locale, 'cancel')}
                  </button>
                </div>
              </form>
            </section>
          )}
          <TaskDiscussion project={project} taskId={visibleTask.id} onChanged={onChanged} />
          <AttachmentPanel project={project} taskId={visibleTask.id} canWrite={canWriteAttachments} onChanged={onChanged} />
        </>
      )}

      {deleteConfirm && visibleTask && (
        <div className="cf-task-confirm-backdrop">
          <section
            ref={deleteDialogFocus.dialogRef}
            className="cf-task-confirm"
            role="alertdialog"
            aria-modal="true"
            aria-busy={writeState === 'loading'}
            aria-labelledby="cf-task-delete-heading"
            aria-describedby="cf-task-delete-description"
            tabIndex={-1}
          >
            <h3 id="cf-task-delete-heading">{taskText(locale, 'confirmDelete')}</h3>
            <p id="cf-task-delete-description">{taskText(locale, 'confirmDeleteDescription', { title: visibleTask.title })}</p>
            <div className="cf-task-form-actions">
              <button type="button" className="cf-task-danger" disabled={writeState === 'loading'} onClick={() => void deleteTask()}>
                {taskText(locale, 'confirm')}
              </button>
              <button
                type="button"
                className="cf-task-secondary"
                disabled={writeState === 'loading'}
                data-modal-initial-focus
                onClick={() => setDeleteConfirm(false)}
              >
                {taskText(locale, 'cancel')}
              </button>
            </div>
          </section>
        </div>
      )}
    </section>
  );
};
