import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { GlobalRole, Locale, MilestoneActionRequest, MilestoneDTO, MilestoneStatus, ProjectDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { useTeamSession } from '../teams/team-session';
import { milestoneApi, type MilestoneAction } from './milestone-api';
import { milestoneText, type MilestoneCopyKey } from './milestone-copy';
import { canManageMilestones, canMentorCheck, milestoneActionFor, milestoneStatusAfter } from './milestone-policy';
import {
  emptyMilestoneValues,
  MilestoneFormFields,
  milestoneValuesFrom,
  validateMilestoneValues,
  type MilestoneField,
  type MilestoneFormErrors,
  type MilestoneValues,
} from './milestone-form';
import { MilestoneTemplateApply } from './milestone-template-apply';
import './milestones.scss';

type UncertainWrite =
  | { kind: 'create'; values: MilestoneValues; listChecked?: boolean; needsAcknowledgement?: boolean; observed?: MilestoneDTO[] }
  | {
      kind: 'update';
      id: number;
      expectedVersion: number;
      values: MilestoneValues;
      listChecked?: boolean;
      observed?: MilestoneDTO;
      needsAcknowledgement?: boolean;
    }
  | {
      kind: 'action';
      id: number;
      expectedVersion: number;
      action: MilestoneAction;
      reason: string;
      expectedStatus: MilestoneStatus;
      listChecked?: boolean;
      observed?: MilestoneDTO;
      needsAcknowledgement?: boolean;
    }
  | {
      kind: 'check';
      id: number;
      expectedVersion: number;
      remarks: string;
      listChecked?: boolean;
      observed?: MilestoneDTO;
      needsAcknowledgement?: boolean;
    }
  | {
      kind: 'delete';
      id: number;
      expectedVersion: number;
      listChecked?: boolean;
      observed?: MilestoneDTO[];
      needsAcknowledgement?: boolean;
    };

type SavedForm = { values: MilestoneValues; expectedVersion: number };
type FieldName = 'title' | 'description' | 'deadline' | 'reason' | 'remarks';

const editableFormFields: FieldName[] = ['title', 'description', 'deadline', 'reason'];

const formatDate = (value: string, locale: Locale): string => {
  const [year, month, day] = value.split('-').map(Number);
  if (![year, month, day].every(Number.isFinite)) return value;
  const date = new Date(Date.UTC(year, month - 1, day, 12));
  return new Intl.DateTimeFormat(locale === 'kk' ? 'kk-KZ' : locale === 'ru' ? 'ru-RU' : 'en-GB', {
    dateStyle: 'medium',
    timeZone: 'UTC',
  }).format(date);
};

const formatInstant = (value: string, locale: Locale): string => {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat(locale === 'kk' ? 'kk-KZ' : locale === 'ru' ? 'ru-RU' : 'en-GB', {
        dateStyle: 'medium',
        timeStyle: 'short',
        timeZone: 'Asia/Almaty',
      }).format(date);
};

const fullName = (person?: { firstName: string; lastName: string }): string =>
  person ? `${person.firstName} ${person.lastName}`.trim() : '';

const outcomeFromError = (error: unknown): { status?: number; fieldErrors: { field?: string; code?: string }[] } => {
  const response = (error as { response?: { status?: number; data?: { fieldErrors?: { field?: string; code?: string }[] } } })?.response;
  return { status: response?.status, fieldErrors: response?.data?.fieldErrors ?? [] };
};

const fieldKey = (field: string, code: string): MilestoneCopyKey | undefined => {
  const name = field.toLowerCase();
  if (name === 'title' || name === 'description' || name === 'deadline' || name === 'reason') {
    if (/notblank|notnull|notempty|blank|required/i.test(code)) return 'required';
    if (/size|max|length/i.test(code)) return 'tooLong';
    if (name === 'deadline' && /date|format/i.test(code)) return 'invalidDate';
    return 'invalidValue';
  }
  if (name === 'remarks') return /size|max|length/i.test(code) ? 'remarksTooLong' : 'invalidValue';
  return undefined;
};

const statusLabelKey = (status: MilestoneStatus): MilestoneCopyKey => `status${status}` as MilestoneCopyKey;

const updateList = (current: MilestoneDTO[], next: MilestoneDTO): MilestoneDTO[] => {
  const rows = current.filter(item => item.id !== next.id);
  rows.push(next);
  return rows.sort((left, right) => left.deadline.localeCompare(right.deadline) || left.id - right.id);
};

const matchesUpdate = (actual: MilestoneDTO, wanted: MilestoneValues): boolean =>
  actual.title === wanted.title.trim() && actual.description === wanted.description.trim() && actual.deadline === wanted.deadline;

export type MilestoneTimelineProps = { project: ProjectDTO; isLeader: boolean; onChanged: () => void; milestoneIdQuery?: string };

const requestedMilestoneFromQuery = (query = ''): { present: boolean; id?: number } => {
  const values = new URLSearchParams(query).getAll('milestoneId');
  if (values.length === 0) return { present: false };
  if (values.length !== 1 || !/^[1-9]\d*$/.test(values[0])) return { present: true };
  const id = Number(values[0]);
  return Number.isSafeInteger(id) ? { present: true, id } : { present: true };
};

export const MilestoneTimeline = ({ project, isLeader, onChanged, milestoneIdQuery = '' }: MilestoneTimelineProps) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role) as GlobalRole;
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const abortRef = useRef<AbortController | undefined>(undefined);
  const busyRef = useRef(false);
  const resourceKey = `${accountId ?? 'anonymous'}:${project.id}`;
  const formKey = `${resourceKey}:form`;
  const requestedMilestone = requestedMilestoneFromQuery(milestoneIdQuery);
  const [milestones, setMilestones] = useState<MilestoneDTO[]>([]);
  const [loadedKey, setLoadedKey] = useState('');
  const [readState, setReadState] = useState<State>('loading');
  const [selectedId, setSelectedId] = useState<number>();
  const [selectedOwner, setSelectedOwner] = useState('');
  const [formOpen, setFormOpen] = useState(false);
  const [editingId, setEditingId] = useState<number>();
  const [formOwner, setFormOwner] = useState('');
  const [values, setValues] = useState<MilestoneValues>(emptyMilestoneValues());
  const [expectedVersion, setExpectedVersion] = useState(0);
  const [formErrors, setFormErrors] = useState<MilestoneFormErrors>({});
  const [actionDraft, setActionDraft] = useState<{ id: number; action: MilestoneAction }>();
  const [actionReason, setActionReason] = useState('');
  const [actionError, setActionError] = useState<MilestoneCopyKey>();
  const [checkDraft, setCheckDraft] = useState<{ id: number; remarks: string }>();
  const [checkError, setCheckError] = useState<MilestoneCopyKey>();
  const [deleteId, setDeleteId] = useState<number>();
  const [writeState, setWriteState] = useState<State>('ready');
  const [writeNotice, setWriteNotice] = useState<MilestoneCopyKey>();
  const [serverConflict, setServerConflict] = useState<MilestoneDTO>();
  const [conflictReadFailed, setConflictReadFailed] = useState(false);
  const [uncertain, setUncertain] = useState<UncertainWrite>();
  const [uncertainOwner, setUncertainOwner] = useState('');
  const [reconciling, setReconciling] = useState(false);

  const visibleState: State = loadedKey === resourceKey ? readState : 'loading';
  const visibleMilestones = loadedKey === resourceKey && readState === 'ready' ? milestones : [];
  const selectedIdForView =
    selectedOwner === resourceKey ? selectedId : requestedMilestone.present ? requestedMilestone.id : visibleMilestones[0]?.id;
  const selected = visibleMilestones.find(item => item.id === selectedIdForView);
  const requestedMilestoneUnavailable =
    requestedMilestone.present &&
    visibleState === 'ready' &&
    !selected &&
    (!requestedMilestone.id || !visibleMilestones.some(row => row.id === requestedMilestone.id));
  const visibleForm = formOpen && formOwner === formKey;
  const formValues = formOwner === formKey ? values : emptyMilestoneValues();
  const visibleUncertain = uncertainOwner === resourceKey ? uncertain : undefined;
  const canManage = canManageMilestones(project, role, isLeader);
  const editable = visibleState === 'ready' && canManage && !visibleUncertain;
  const canAct = role === 'STUDENT' && isLeader && project.status === 'IN_PROGRESS';

  const clearOldVisibleData = (nextState: State) => {
    setMilestones([]);
    setSelectedId(undefined);
    setSelectedOwner(resourceKey);
    setLoadedKey(resourceKey);
    setReadState(nextState);
    setFormOpen(false);
    setEditingId(undefined);
    setServerConflict(undefined);
    setConflictReadFailed(false);
  };

  const loadList = useCallback(async (): Promise<MilestoneDTO[] | undefined> => {
    const current = sessionRef.current.capture();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setReadState('loading');
    if (!Number.isSafeInteger(project.id) || project.id < 1) {
      setMilestones([]);
      setLoadedKey(resourceKey);
      setReadState('denied');
      return undefined;
    }
    try {
      const rows = await milestoneApi.list(project.id, controller.signal);
      if (!current() || controller.signal.aborted) return undefined;
      if (!Array.isArray(rows) || rows.some(row => row.projectId !== project.id)) {
        setMilestones([]);
        setLoadedKey(resourceKey);
        setReadState('error');
        return undefined;
      }
      setMilestones(rows);
      setLoadedKey(resourceKey);
      setReadState('ready');
      setSelectedOwner(resourceKey);
      setSelectedId(previous =>
        requestedMilestone.present ? requestedMilestone.id : rows.some(row => row.id === previous) ? previous : rows[0]?.id,
      );
      return rows;
    } catch (error) {
      if (!current() || controller.signal.aborted) return undefined;
      setMilestones([]);
      setSelectedId(undefined);
      setSelectedOwner(resourceKey);
      setLoadedKey(resourceKey);
      setReadState(requestState(error));
      return undefined;
    }
  }, [project.id, requestedMilestone.id, requestedMilestone.present, resourceKey]);

  useEffect(() => {
    void loadList();
    return () => abortRef.current?.abort();
  }, [loadList]);

  useEffect(() => {
    setFormOpen(false);
    setEditingId(undefined);
    setFormOwner('');
    setActionDraft(undefined);
    setCheckDraft(undefined);
    setDeleteId(undefined);
    setServerConflict(undefined);
    const stored = accountId
      ? (draftState.get(accountId, 'milestone-uncertain', String(project.id)) as UncertainWrite | undefined)
      : undefined;
    setUncertain(stored);
    setUncertainOwner(resourceKey);
  }, [accountId, project.id, resourceKey]);

  const setCurrentList = (rows: MilestoneDTO[]) => {
    setMilestones(rows);
    setLoadedKey(resourceKey);
    setReadState('ready');
    setSelectedOwner(resourceKey);
    setSelectedId(previous => (rows.some(row => row.id === previous) ? previous : rows[0]?.id));
  };

  const applyServerMilestone = (row: MilestoneDTO): boolean => {
    if (row.projectId !== project.id) {
      clearOldVisibleData('denied');
      return false;
    }
    setMilestones(current => updateList(current, row));
    setLoadedKey(resourceKey);
    setReadState('ready');
    setSelectedId(row.id);
    setSelectedOwner(resourceKey);
    return true;
  };

  const rememberUncertain = (operation: UncertainWrite) => {
    setUncertain(operation);
    setUncertainOwner(resourceKey);
    if (accountId) draftState.set(accountId, 'milestone-uncertain', String(project.id), operation);
    setWriteState('unknown');
    setWriteNotice(undefined);
  };

  const clearUncertain = () => {
    setUncertain(undefined);
    setUncertainOwner(resourceKey);
    if (accountId) draftState.delete(accountId, 'milestone-uncertain', String(project.id));
    setWriteState('ready');
  };

  const rememberForm = (next: MilestoneValues, version = expectedVersion, id = editingId) => {
    if (!accountId) return;
    const key = `${project.id}:${id ?? 'new'}`;
    draftState.set(accountId, 'milestone-edit', key, { values: next, expectedVersion: version });
  };

  const beginCreate = () => {
    if (!editable || visibleUncertain || visibleState !== 'ready') return;
    const saved = accountId ? (draftState.get(accountId, 'milestone-edit', `${project.id}:new`) as SavedForm | undefined) : undefined;
    setValues(saved?.values ?? emptyMilestoneValues());
    setExpectedVersion(0);
    setEditingId(undefined);
    setFormOwner(formKey);
    setFormErrors({});
    setWriteState('ready');
    setWriteNotice(undefined);
    setConflictReadFailed(false);
    setFormOpen(true);
    setActionDraft(undefined);
    setCheckDraft(undefined);
  };

  const beginEdit = (row: MilestoneDTO) => {
    if (!editable) return;
    const saved = accountId ? (draftState.get(accountId, 'milestone-edit', `${project.id}:${row.id}`) as SavedForm | undefined) : undefined;
    setValues(saved?.values ?? milestoneValuesFrom(row));
    setExpectedVersion(saved?.expectedVersion ?? row.version);
    setEditingId(row.id);
    setFormOwner(formKey);
    setFormErrors({});
    setWriteState('ready');
    setWriteNotice(undefined);
    setServerConflict(undefined);
    setConflictReadFailed(false);
    setFormOpen(true);
    setActionDraft(undefined);
    setCheckDraft(undefined);
  };

  const changeForm = (field: MilestoneField, value: string) => {
    const next = { ...formValues, [field]: value };
    setValues(next);
    setFormOwner(formKey);
    setFormErrors(previous => ({ ...previous, [field]: undefined }));
    rememberForm(next, expectedVersion, editingId);
  };

  const formIsDirty = useMemo(() => {
    if (!visibleForm) return false;
    if (editingId === undefined) return Object.values(formValues).some(value => value.trim().length > 0);
    const original = visibleMilestones.find(row => row.id === editingId);
    if (!original) return true;
    return (
      formValues.title !== original.title ||
      formValues.description !== original.description ||
      formValues.deadline !== original.deadline ||
      formValues.reason.trim().length > 0
    );
  }, [editingId, formValues, visibleForm, visibleMilestones]);

  const closeForm = () => {
    if (formIsDirty && !window.confirm(milestoneText(locale, 'discardChanges'))) return;
    if (accountId) draftState.delete(accountId, 'milestone-edit', `${project.id}:${editingId ?? 'new'}`);
    setFormOpen(false);
    setEditingId(undefined);
    setFormErrors({});
    setWriteState('ready');
    setServerConflict(undefined);
    setConflictReadFailed(false);
  };

  const showDeniedWrite = (state: State) => {
    if (state === 'denied' || state === 'expired') clearOldVisibleData(state);
  };

  const readConflict = async (id: number) => {
    const current = sessionRef.current.current();
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setConflictReadFailed(false);
    try {
      const fresh = await milestoneApi.get(id, controller.signal);
      if (!current() || controller.signal.aborted) return;
      if (fresh.projectId !== project.id) {
        clearOldVisibleData('denied');
        return;
      }
      setServerConflict(fresh);
      setConflictReadFailed(false);
      applyServerMilestone(fresh);
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      const next = requestState(error);
      if (next === 'denied' || next === 'expired') {
        setConflictReadFailed(false);
        showDeniedWrite(next);
      } else setConflictReadFailed(true);
    }
  };

  const applyServerValidation = (error: unknown, setErrors: (errors: MilestoneFormErrors) => void) => {
    const mapped: MilestoneFormErrors = {};
    const details = outcomeFromError(error);
    for (const item of details.fieldErrors) {
      if (!item.field) continue;
      const key = fieldKey(item.field, item.code ?? '');
      if (key && editableFormFields.includes(item.field.toLowerCase() as FieldName)) {
        mapped[item.field.toLowerCase() as MilestoneField] = key;
      }
    }
    setErrors(mapped);
    setWriteState('error');
    setWriteNotice(undefined);
  };

  const handleWriteFailure = async (error: unknown, milestoneId?: number, setErrors?: (errors: MilestoneFormErrors) => void) => {
    const { status } = outcomeFromError(error);
    const next = requestState(error, true);
    if (status === 400) {
      if (setErrors) applyServerValidation(error, setErrors);
      else {
        setWriteState('error');
        setWriteNotice('writeError');
      }
      return;
    }
    if (next === 'conflict') {
      setWriteState('conflict');
      setWriteNotice('conflict');
      setServerConflict(undefined);
      setConflictReadFailed(false);
      if (milestoneId) await readConflict(milestoneId);
      return;
    }
    showDeniedWrite(next);
    setWriteState(next);
    setWriteNotice(next === 'expired' ? 'expired' : next === 'denied' ? 'denied' : 'writeError');
  };

  const submitForm = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!editable || busyRef.current || visibleUncertain || writeState === 'conflict') return;
    const errors = validateMilestoneValues(formValues, project.deadline, editingId !== undefined);
    setFormErrors(errors);
    if (Object.keys(errors).length > 0) {
      setWriteState('error');
      setWriteNotice(undefined);
      return;
    }
    const wanted: MilestoneValues = {
      title: formValues.title.trim(),
      description: formValues.description.trim(),
      deadline: formValues.deadline,
      reason: formValues.reason.trim(),
    };
    const current = sessionRef.current.current();
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    setServerConflict(undefined);
    try {
      if (editingId === undefined) {
        const created = await milestoneApi.create({
          projectId: project.id,
          title: wanted.title,
          description: wanted.description,
          deadline: wanted.deadline,
        });
        if (!current()) return;
        if (!applyServerMilestone(created)) return;
        setFormOpen(false);
        setFormErrors({});
        setWriteState('ready');
        setWriteNotice('created');
        if (accountId) draftState.delete(accountId, 'milestone-edit', `${project.id}:new`);
        onChanged();
      } else {
        const updated = await milestoneApi.update(editingId, {
          title: wanted.title,
          description: wanted.description,
          deadline: wanted.deadline,
          reason: wanted.reason,
          expectedVersion,
        });
        if (!current()) return;
        if (!applyServerMilestone(updated)) return;
        setFormOpen(false);
        setFormErrors({});
        setWriteState('ready');
        setWriteNotice('saved');
        if (accountId) draftState.delete(accountId, 'milestone-edit', `${project.id}:${editingId}`);
        onChanged();
      }
    } catch (error) {
      if (!current()) return;
      const state = requestState(error, true);
      if (state === 'unknown') {
        rememberUncertain(
          editingId === undefined ? { kind: 'create', values: wanted } : { kind: 'update', id: editingId, expectedVersion, values: wanted },
        );
      } else await handleWriteFailure(error, editingId, setFormErrors);
    } finally {
      busyRef.current = false;
    }
  };

  const beginAction = (row: MilestoneDTO, action: MilestoneAction) => {
    if (!canAct || visibleUncertain || milestoneActionFor(project, role, isLeader, row) !== action) return;
    setActionDraft({ id: row.id, action });
    setActionReason('');
    setActionError(undefined);
    setWriteState('ready');
    setWriteNotice(undefined);
    setFormOpen(false);
    setCheckDraft(undefined);
  };

  const submitAction = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!actionDraft || !canAct || busyRef.current || visibleUncertain) return;
    const row = visibleMilestones.find(item => item.id === actionDraft.id);
    if (!row || milestoneActionFor(project, role, isLeader, row) !== actionDraft.action) return;
    if (!actionReason.trim()) {
      setActionError('reasonRequired');
      return;
    }
    if (actionReason.trim().length > 10000) {
      setActionError('tooLong');
      return;
    }
    const reason = actionReason.trim();
    const current = sessionRef.current.current();
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    try {
      const request: MilestoneActionRequest = { expectedVersion: row.version, reason };
      const updated = await milestoneApi.action(row.id, actionDraft.action, request);
      if (!current()) return;
      if (!applyServerMilestone(updated)) return;
      setActionDraft(undefined);
      setActionReason('');
      setActionError(undefined);
      setWriteState('ready');
      setWriteNotice('actionSaved');
      onChanged();
    } catch (error) {
      if (!current()) return;
      if (requestState(error, true) === 'unknown') {
        rememberUncertain({
          kind: 'action',
          id: row.id,
          expectedVersion: row.version,
          action: actionDraft.action,
          reason,
          expectedStatus: milestoneStatusAfter(actionDraft.action),
        });
      } else await handleWriteFailure(error, row.id);
    } finally {
      busyRef.current = false;
    }
  };

  const beginCheck = (row: MilestoneDTO) => {
    if (!canMentorCheck(project, role, accountId, row) || visibleUncertain) return;
    setCheckDraft({ id: row.id, remarks: '' });
    setCheckError(undefined);
    setWriteState('ready');
    setWriteNotice(undefined);
    setFormOpen(false);
    setActionDraft(undefined);
  };

  const submitCheck = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!checkDraft || busyRef.current || visibleUncertain) return;
    const row = visibleMilestones.find(item => item.id === checkDraft.id);
    if (!row || !canMentorCheck(project, role, accountId, row)) return;
    const remarks = checkDraft.remarks.trim();
    if (remarks.length > 10000) {
      setCheckError('remarksTooLong');
      return;
    }
    const current = sessionRef.current.current();
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    try {
      const updated = await milestoneApi.check(row.id, { expectedVersion: row.version, ...(remarks ? { remarks } : {}) });
      if (!current()) return;
      if (!applyServerMilestone(updated)) return;
      setCheckDraft(undefined);
      setCheckError(undefined);
      setWriteState('ready');
      setWriteNotice('checkSaved');
      onChanged();
    } catch (error) {
      if (!current()) return;
      if (requestState(error, true) === 'unknown') {
        rememberUncertain({ kind: 'check', id: row.id, expectedVersion: row.version, remarks });
      } else await handleWriteFailure(error, row.id);
    } finally {
      busyRef.current = false;
    }
  };

  const requestDelete = (row: MilestoneDTO) => {
    if (!canManage || visibleUncertain) return;
    setDeleteId(row.id);
    setWriteState('ready');
    setWriteNotice(undefined);
    setFormOpen(false);
    setActionDraft(undefined);
    setCheckDraft(undefined);
  };

  const confirmDelete = async () => {
    if (deleteId === undefined || !canManage || busyRef.current || visibleUncertain) return;
    const row = visibleMilestones.find(item => item.id === deleteId);
    if (!row) return;
    const current = sessionRef.current.current();
    busyRef.current = true;
    setWriteState('loading');
    setWriteNotice(undefined);
    try {
      await milestoneApi.remove(row.id, row.version);
      if (!current()) return;
      setMilestones(previous => previous.filter(item => item.id !== row.id));
      setSelectedId(undefined);
      setDeleteId(undefined);
      setWriteState('ready');
      setWriteNotice('deleted');
      onChanged();
    } catch (error) {
      if (!current()) return;
      if (requestState(error, true) === 'unknown') {
        rememberUncertain({ kind: 'delete', id: row.id, expectedVersion: row.version });
      } else await handleWriteFailure(error, row.id);
    } finally {
      busyRef.current = false;
    }
  };

  const uncertainMatches = (operation: UncertainWrite, row: MilestoneDTO): boolean => {
    if ('id' in operation && row.id !== operation.id) return false;
    if (operation.kind === 'update') return row.version === operation.expectedVersion + 1 && matchesUpdate(row, operation.values);
    if (operation.kind === 'action') return row.version === operation.expectedVersion + 1 && row.status === operation.expectedStatus;
    if (operation.kind === 'check') {
      return (
        row.version === operation.expectedVersion + 1 && row.checkedBy?.id === accountId && (row.checkRemarks ?? '') === operation.remarks
      );
    }
    return false;
  };

  const reconcile = async () => {
    if (!visibleUncertain || reconciling) return;
    setReconciling(true);
    setWriteState('loading');
    const current = sessionRef.current.current();
    const controller = new AbortController();
    abortRef.current?.abort();
    abortRef.current = controller;
    try {
      if (visibleUncertain.kind === 'create' || visibleUncertain.kind === 'delete') {
        const rows = await milestoneApi.list(project.id, controller.signal);
        if (!current() || controller.signal.aborted) return;
        if (rows.some(row => row.projectId !== project.id)) {
          clearOldVisibleData('denied');
          return;
        }
        setCurrentList(rows);
        if (visibleUncertain.kind === 'create') {
          rememberUncertain({ ...visibleUncertain, listChecked: true, observed: rows });
        } else {
          const observed = rows.find(row => row.id === visibleUncertain.id);
          if (!observed) rememberUncertain({ ...visibleUncertain, listChecked: true, observed: rows, needsAcknowledgement: true });
          else if (observed.version === visibleUncertain.expectedVersion) {
            clearUncertain();
            setWriteNotice('unchanged');
          } else rememberUncertain({ ...visibleUncertain, observed: rows, needsAcknowledgement: true });
        }
        return;
      }
      const row = await milestoneApi.get(visibleUncertain.id, controller.signal);
      if (!current() || controller.signal.aborted) return;
      if (row.projectId !== project.id) {
        clearOldVisibleData('denied');
        return;
      }
      applyServerMilestone(row);
      if (uncertainMatches(visibleUncertain, row)) {
        clearUncertain();
        setWriteNotice(visibleUncertain.kind === 'check' ? 'checkSaved' : visibleUncertain.kind === 'action' ? 'actionSaved' : 'saved');
        if (visibleUncertain.kind === 'update' && accountId) {
          draftState.delete(accountId, 'milestone-edit', `${project.id}:${visibleUncertain.id}`);
        }
        setActionDraft(undefined);
        setCheckDraft(undefined);
        setFormOpen(false);
        onChanged();
      } else if (row.version === visibleUncertain.expectedVersion) {
        clearUncertain();
        setWriteNotice('unchanged');
      } else {
        rememberUncertain({ ...visibleUncertain, observed: row, needsAcknowledgement: true });
        setWriteNotice('changedUnknown');
      }
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      if (requestState(error) === 'expired') clearOldVisibleData('expired');
      else if (requestState(error) === 'denied') {
        if ('id' in visibleUncertain && visibleUncertain.id) {
          try {
            const rows = await milestoneApi.list(project.id, controller.signal);
            if (!current() || controller.signal.aborted) return;
            setCurrentList(rows);
            if (visibleUncertain.kind === 'delete') {
              rememberUncertain({ ...visibleUncertain, observed: rows, needsAcknowledgement: true });
            } else {
              const rowStillVisible = rows.find(row => row.id === visibleUncertain.id);
              if (!rowStillVisible) rememberUncertain({ ...visibleUncertain, listChecked: true, needsAcknowledgement: true });
              else rememberUncertain({ ...visibleUncertain, observed: rowStillVisible, needsAcknowledgement: true });
            }
          } catch (listError) {
            if (current() && !controller.signal.aborted) clearOldVisibleData(requestState(listError));
          }
        } else clearOldVisibleData('denied');
      } else {
        setWriteState('unknown');
        setWriteNotice('unknownWrite');
      }
    } finally {
      if (current()) setReconciling(false);
    }
  };

  const acknowledgeUnknown = () => {
    if (!visibleUncertain || (!visibleUncertain.needsAcknowledgement && !visibleUncertain.listChecked)) return;
    const observed = visibleUncertain.observed;
    const serverRow = observed && !Array.isArray(observed) ? observed : undefined;
    setServerConflict(serverRow);
    clearUncertain();
    setWriteNotice(visibleUncertain.needsAcknowledgement ? 'changedUnknown' : undefined);
    if (visibleUncertain.needsAcknowledgement) setWriteState('conflict');
  };

  const applyServerValues = () => {
    if (!serverConflict || !sessionRef.current.current()) return;
    if (!applyServerMilestone(serverConflict)) return;
    if (editingId === serverConflict.id) {
      const next = milestoneValuesFrom(serverConflict);
      setValues(next);
      setExpectedVersion(serverConflict.version);
      setFormOwner(formKey);
      setFormErrors({});
      rememberForm(next, serverConflict.version, serverConflict.id);
    }
    setActionError(undefined);
    setServerConflict(undefined);
    setConflictReadFailed(false);
    setWriteState('ready');
    setWriteNotice(undefined);
  };

  const keepDraft = () => {
    if (!editable || !visibleForm || !serverConflict || editingId !== serverConflict.id || !sessionRef.current.current()) return;
    const next = { ...formValues };
    setValues(next);
    setExpectedVersion(serverConflict.version);
    setFormOwner(formKey);
    setFormErrors({});
    rememberForm(next, serverConflict.version, serverConflict.id);
    setServerConflict(undefined);
    setConflictReadFailed(false);
    setWriteState('ready');
    setWriteNotice(undefined);
  };

  const closeConflict = () => {
    setServerConflict(undefined);
    setConflictReadFailed(false);
    setWriteState('ready');
    setWriteNotice(undefined);
  };

  const selectMilestone = (id: number) => {
    if (visibleForm && formIsDirty && !window.confirm(milestoneText(locale, 'discardChanges'))) return;
    if (visibleForm) {
      if (accountId) draftState.delete(accountId, 'milestone-edit', `${project.id}:${editingId ?? 'new'}`);
      setFormOpen(false);
      setEditingId(undefined);
      setFormErrors({});
      setServerConflict(undefined);
    }
    setSelectedId(id);
    setSelectedOwner(resourceKey);
    setActionDraft(undefined);
    setCheckDraft(undefined);
    setDeleteId(undefined);
    setWriteNotice(undefined);
  };

  const renderState = (state: State) => {
    const key: MilestoneCopyKey =
      state === 'loading' ? 'readLoading' : state === 'expired' ? 'expired' : state === 'denied' ? 'denied' : 'readError';
    return (
      <div className="cf-milestone-state" role={state === 'loading' ? 'status' : 'alert'}>
        <p>{milestoneText(locale, key)}</p>
        {state !== 'loading' && state !== 'denied' && state !== 'expired' && (
          <button type="button" className="cf-milestone-link" onClick={() => void loadList()}>
            {milestoneText(locale, 'retry')}
          </button>
        )}
      </div>
    );
  };

  return (
    <section className="cf-milestone-timeline" aria-labelledby="cf-milestone-heading">
      <header className="cf-milestone-heading">
        <div>
          <h2 id="cf-milestone-heading">{milestoneText(locale, 'title')}</h2>
          {visibleState === 'ready' && <p>{milestoneText(locale, 'stageCount', { count: visibleMilestones.length })}</p>}
        </div>
        {visibleState === 'ready' && canManage && !visibleUncertain && (
          <button type="button" className="cf-milestone-primary" onClick={beginCreate}>
            {milestoneText(locale, 'create')}
          </button>
        )}
      </header>
      {visibleState === 'ready' && canManage && !visibleUncertain && (
        <MilestoneTemplateApply
          project={project}
          disabled={visibleForm || writeState === 'loading'}
          onApplied={() => {
            void loadList();
            onChanged();
          }}
        />
      )}

      {visibleState !== 'ready' && renderState(visibleState)}

      {visibleState === 'ready' && visibleUncertain && (
        <div className="cf-milestone-alert" role="alert">
          <p>
            {milestoneText(
              locale,
              visibleUncertain.kind === 'create' ? 'unknownCreate' : visibleUncertain.kind === 'delete' ? 'unknownDelete' : 'unknownWrite',
            )}
          </p>
          {(visibleUncertain.kind === 'create' ||
            visibleUncertain.kind === 'delete' ||
            visibleUncertain.kind === 'update' ||
            visibleUncertain.kind === 'action' ||
            visibleUncertain.kind === 'check') && (
            <button type="button" className="cf-milestone-secondary" disabled={reconciling} onClick={() => void reconcile()}>
              {milestoneText(
                locale,
                visibleUncertain.kind === 'create' || visibleUncertain.kind === 'delete' ? 'reconcileCreate' : 'reconcile',
              )}
            </button>
          )}
          {(visibleUncertain.listChecked || visibleUncertain.needsAcknowledgement) && (
            <div className="cf-milestone-uncertain-result">
              <p>{milestoneText(locale, visibleUncertain.needsAcknowledgement ? 'changedUnknown' : 'listChecked')}</p>
              {visibleUncertain.observed && !Array.isArray(visibleUncertain.observed) && (
                <p>{milestoneText(locale, 'currentServerVersion', { version: visibleUncertain.observed.version })}</p>
              )}
              <button type="button" className="cf-milestone-secondary" onClick={acknowledgeUnknown}>
                {milestoneText(locale, 'acknowledge')}
              </button>
            </div>
          )}
        </div>
      )}

      {visibleState === 'ready' && visibleMilestones.length === 0 && !requestedMilestoneUnavailable && (
        <div className="cf-milestone-empty">
          <p>{milestoneText(locale, 'empty')}</p>
        </div>
      )}

      {requestedMilestoneUnavailable && (
        <div className="cf-milestone-state" role="alert">
          <p>{milestoneText(locale, 'denied')}</p>
        </div>
      )}

      {visibleState === 'ready' && visibleMilestones.length === 0 && visibleForm && (
        <form className="cf-milestone-edit-form" onSubmit={submitForm}>
          <h3>{milestoneText(locale, 'create')}</h3>
          <MilestoneFormFields
            locale={locale}
            values={formValues}
            errors={formErrors}
            onChange={changeForm}
            reasonRequired={false}
            projectDeadline={project.deadline}
          />
          {writeState === 'loading' && <p role="status">{milestoneText(locale, 'saving')}</p>}
          {writeState === 'error' && (
            <p className="cf-milestone-field-error" role="alert">
              {milestoneText(locale, 'writeError')}
            </p>
          )}
          <div className="cf-milestone-actions">
            <button type="submit" className="cf-milestone-primary" disabled={writeState === 'loading' || Boolean(visibleUncertain)}>
              {milestoneText(locale, 'save')}
            </button>
            <button type="button" className="cf-milestone-secondary" onClick={closeForm}>
              {milestoneText(locale, 'cancel')}
            </button>
          </div>
        </form>
      )}

      {visibleState === 'ready' && visibleMilestones.length > 0 && (
        <>
          <ol className="cf-milestone-rail" aria-label={milestoneText(locale, 'title')}>
            {visibleMilestones.map((row, index) => {
              const active = row.id === selectedIdForView;
              const step = String(index + 1).padStart(2, '0');
              return (
                <li key={row.id} className={`cf-milestone-rail-item${active ? ' is-selected' : ''}`}>
                  <button
                    type="button"
                    className="cf-milestone-rail-button"
                    aria-current={active ? 'step' : undefined}
                    onClick={() => selectMilestone(row.id)}
                  >
                    <span className="cf-milestone-number" aria-hidden="true">
                      {step}
                    </span>
                    <span className="cf-milestone-step-label">{milestoneText(locale, 'stage', { number: index + 1 })}</span>
                    <span className="cf-milestone-step-title">{row.title}</span>
                    <span className="cf-milestone-step-date">{formatDate(row.deadline, locale)}</span>
                    <span className="cf-milestone-step-status">{milestoneText(locale, statusLabelKey(row.status))}</span>
                    {row.overdue && <span className="cf-milestone-overdue">{milestoneText(locale, 'overdue')}</span>}
                  </button>
                </li>
              );
            })}
          </ol>

          {selected && (
            <article className="cf-milestone-detail" aria-labelledby="cf-milestone-detail-title">
              <header className="cf-milestone-detail-header">
                <div>
                  <p className="cf-milestone-detail-index">
                    {milestoneText(locale, 'stage', { number: visibleMilestones.findIndex(row => row.id === selected.id) + 1 })}
                  </p>
                  <h3 id="cf-milestone-detail-title">{selected.title}</h3>
                </div>
                <span className="cf-milestone-status">{milestoneText(locale, statusLabelKey(selected.status))}</span>
              </header>
              <p className="cf-milestone-description">{selected.description}</p>
              <dl className="cf-milestone-metadata">
                <div>
                  <dt>{milestoneText(locale, 'deadline')}</dt>
                  <dd>{formatDate(selected.deadline, locale)}</dd>
                </div>
                {selected.overdue && (
                  <div>
                    <dt>{milestoneText(locale, 'status')}</dt>
                    <dd className="cf-milestone-overdue">{milestoneText(locale, 'overdue')}</dd>
                  </div>
                )}
                {selected.completedAt && (
                  <div>
                    <dt>{milestoneText(locale, 'completedAt')}</dt>
                    <dd>{formatInstant(selected.completedAt, locale)}</dd>
                  </div>
                )}
                {selected.completedBy && (
                  <div>
                    <dt>{milestoneText(locale, 'completedBy')}</dt>
                    <dd>{fullName(selected.completedBy)}</dd>
                  </div>
                )}
                {selected.checkedAt && (
                  <div>
                    <dt>{milestoneText(locale, 'checkedAt')}</dt>
                    <dd>{formatInstant(selected.checkedAt, locale)}</dd>
                  </div>
                )}
                {selected.checkedBy && (
                  <div>
                    <dt>{milestoneText(locale, 'checkedBy')}</dt>
                    <dd>{fullName(selected.checkedBy)}</dd>
                  </div>
                )}
                {selected.checkRemarks && (
                  <div className="cf-milestone-remarks">
                    <dt>{milestoneText(locale, 'checkRemarks')}</dt>
                    <dd>{selected.checkRemarks}</dd>
                  </div>
                )}
                <div>
                  <dt>{milestoneText(locale, 'createdAt')}</dt>
                  <dd>{formatInstant(selected.createdAt, locale)}</dd>
                </div>
                <div>
                  <dt>{milestoneText(locale, 'updatedAt')}</dt>
                  <dd>{formatInstant(selected.updatedAt, locale)}</dd>
                </div>
              </dl>
              {!selected.checkedAt && <p className="cf-milestone-note">{milestoneText(locale, 'noCheck')}</p>}
              <p className="cf-milestone-note">{milestoneText(locale, 'eventHistoryUnavailable')}</p>
              <p className="cf-milestone-note">{milestoneText(locale, 'notRequiredForFinal')}</p>

              {writeState === 'conflict' && serverConflict && !visibleForm && (
                <div className="cf-milestone-conflict" role="alert">
                  <p>{milestoneText(locale, 'conflict')}</p>
                  <p>{milestoneText(locale, 'currentServerVersion', { version: serverConflict.version })}</p>
                  <p>{milestoneText(locale, statusLabelKey(serverConflict.status))}</p>
                  <button type="button" className="cf-milestone-secondary" onClick={applyServerValues}>
                    {milestoneText(locale, 'useServerValues')}
                  </button>
                  <button type="button" className="cf-milestone-secondary" onClick={closeConflict}>
                    {milestoneText(locale, 'keepDraft')}
                  </button>
                </div>
              )}

              {visibleState === 'ready' && !visibleUncertain && (
                <div className="cf-milestone-actions">
                  {canManage && (
                    <button type="button" className="cf-milestone-secondary" onClick={() => beginEdit(selected)}>
                      {milestoneText(locale, 'edit')}
                    </button>
                  )}
                  {canManage && (
                    <button type="button" className="cf-milestone-danger" onClick={() => requestDelete(selected)}>
                      {milestoneText(locale, 'remove')}
                    </button>
                  )}
                  {(() => {
                    const action = milestoneActionFor(project, role, isLeader, selected);
                    return action ? (
                      <button type="button" className="cf-milestone-secondary" onClick={() => beginAction(selected, action)}>
                        {milestoneText(locale, action)}
                      </button>
                    ) : null;
                  })()}
                  {canMentorCheck(project, role, accountId, selected) && (
                    <button type="button" className="cf-milestone-primary" onClick={() => beginCheck(selected)}>
                      {milestoneText(locale, 'check')}
                    </button>
                  )}
                </div>
              )}

              {!canManage && !canAct && role !== 'MENTOR' && <p className="cf-milestone-note">{milestoneText(locale, 'noPermission')}</p>}

              {deleteId === selected.id && (
                <div className="cf-milestone-confirm" role="alertdialog" aria-labelledby="cf-milestone-delete-title">
                  <p id="cf-milestone-delete-title">{milestoneText(locale, 'confirmRemove')}</p>
                  <button
                    type="button"
                    className="cf-milestone-danger"
                    disabled={writeState === 'loading'}
                    onClick={() => void confirmDelete()}
                  >
                    {milestoneText(locale, 'confirm')}
                  </button>
                  <button type="button" className="cf-milestone-secondary" onClick={() => setDeleteId(undefined)}>
                    {milestoneText(locale, 'cancel')}
                  </button>
                </div>
              )}

              {actionDraft?.id === selected.id && (
                <form className="cf-milestone-action-form" onSubmit={submitAction}>
                  <label htmlFor="cf-milestone-action-reason">{milestoneText(locale, 'actionReason')}</label>
                  <textarea
                    id="cf-milestone-action-reason"
                    rows={3}
                    maxLength={10000}
                    value={actionReason}
                    aria-invalid={Boolean(actionError)}
                    onChange={event => {
                      setActionReason(event.target.value);
                      setActionError(undefined);
                    }}
                  />
                  {actionError && <span className="cf-milestone-field-error">{milestoneText(locale, actionError)}</span>}
                  <div className="cf-milestone-actions">
                    <button type="submit" className="cf-milestone-primary" disabled={writeState === 'loading'}>
                      {milestoneText(locale, actionDraft.action)}
                    </button>
                    <button type="button" className="cf-milestone-secondary" onClick={() => setActionDraft(undefined)}>
                      {milestoneText(locale, 'cancel')}
                    </button>
                  </div>
                </form>
              )}

              {checkDraft?.id === selected.id && (
                <form className="cf-milestone-action-form" onSubmit={submitCheck}>
                  <label htmlFor="cf-milestone-check-remarks">{milestoneText(locale, 'remarks')}</label>
                  <textarea
                    id="cf-milestone-check-remarks"
                    rows={3}
                    maxLength={10000}
                    value={checkDraft.remarks}
                    aria-invalid={Boolean(checkError)}
                    onChange={event => {
                      setCheckDraft({ ...checkDraft, remarks: event.target.value });
                      setCheckError(undefined);
                    }}
                  />
                  {checkError && <span className="cf-milestone-field-error">{milestoneText(locale, checkError)}</span>}
                  <div className="cf-milestone-actions">
                    <button type="submit" className="cf-milestone-primary" disabled={writeState === 'loading'}>
                      {milestoneText(locale, 'check')}
                    </button>
                    <button type="button" className="cf-milestone-secondary" onClick={() => setCheckDraft(undefined)}>
                      {milestoneText(locale, 'cancel')}
                    </button>
                  </div>
                </form>
              )}

              {visibleForm && (editingId === undefined || editingId === selected.id) && (
                <form className="cf-milestone-edit-form" onSubmit={submitForm}>
                  <h4>{milestoneText(locale, editingId === undefined ? 'create' : 'edit')}</h4>
                  {writeState === 'conflict' && serverConflict && (
                    <div className="cf-milestone-conflict" role="alert">
                      <p>{milestoneText(locale, 'conflict')}</p>
                      <p>{milestoneText(locale, 'currentServerVersion', { version: serverConflict.version })}</p>
                      <section className="cf-milestone-conflict-values" aria-label={milestoneText(locale, 'currentServerValues')}>
                        <h5>{milestoneText(locale, 'currentServerValues')}</h5>
                        <dl>
                          <div>
                            <dt>{milestoneText(locale, 'titleField')}</dt>
                            <dd>{serverConflict.title}</dd>
                          </div>
                          <div>
                            <dt>{milestoneText(locale, 'description')}</dt>
                            <dd>{serverConflict.description}</dd>
                          </div>
                          <div>
                            <dt>{milestoneText(locale, 'deadline')}</dt>
                            <dd>{formatDate(serverConflict.deadline, locale)}</dd>
                          </div>
                        </dl>
                      </section>
                      <button type="button" className="cf-milestone-secondary" onClick={applyServerValues}>
                        {milestoneText(locale, 'useServerValues')}
                      </button>
                      <button type="button" className="cf-milestone-secondary" onClick={keepDraft}>
                        {milestoneText(locale, 'keepDraft')}
                      </button>
                    </div>
                  )}
                  {writeState === 'conflict' && !serverConflict && conflictReadFailed && editingId !== undefined && (
                    <div className="cf-milestone-conflict" role="alert">
                      <p>{milestoneText(locale, 'readError')}</p>
                      <button type="button" className="cf-milestone-secondary" onClick={() => void readConflict(editingId)}>
                        {milestoneText(locale, 'retry')}
                      </button>
                    </div>
                  )}
                  <MilestoneFormFields
                    locale={locale}
                    values={formValues}
                    errors={formErrors}
                    onChange={changeForm}
                    reasonRequired={editingId !== undefined}
                    projectDeadline={project.deadline}
                  />
                  {writeState === 'loading' && <p role="status">{milestoneText(locale, 'saving')}</p>}
                  {writeState === 'error' && (
                    <p className="cf-milestone-field-error" role="alert">
                      {milestoneText(locale, 'writeError')}
                    </p>
                  )}
                  <div className="cf-milestone-actions">
                    <button
                      type="submit"
                      className="cf-milestone-primary"
                      disabled={writeState === 'loading' || writeState === 'conflict' || Boolean(visibleUncertain)}
                    >
                      {milestoneText(locale, 'save')}
                    </button>
                    <button type="button" className="cf-milestone-secondary" onClick={closeForm}>
                      {milestoneText(locale, 'cancel')}
                    </button>
                  </div>
                </form>
              )}
            </article>
          )}
        </>
      )}

      {visibleState === 'ready' &&
        writeNotice &&
        !(writeState === 'conflict' && (serverConflict || (visibleForm && conflictReadFailed))) && (
          <p
            className={writeState === 'error' || writeState === 'unknown' ? 'cf-milestone-alert' : 'cf-milestone-success'}
            role={writeState === 'error' || writeState === 'unknown' ? 'alert' : 'status'}
          >
            {milestoneText(locale, writeNotice)}
          </p>
        )}
    </section>
  );
};
