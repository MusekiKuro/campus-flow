import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { CategoryDTO, Locale, ProjectDTO, ProjectStatus, ProjectUpdateRequest, TeamDTO } from 'app/shared/api/campusflow';
import { draftState } from '../shared/draft-state';
import { requestState, type RequestState as State } from '../shared/api-client';
import { message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from '../teams/team-api';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';
import './projects.scss';

type ProjectFields = { title: string; description: string; teamId: string; categoryId: string; startDate: string; deadline: string };
type Guard = 'none' | 'unknown-create' | 'unknown-update' | 'conflict-create' | 'conflict-update';
type StoredDraft = ProjectFields & { guard?: Guard; expectedVersion?: number; submitted?: ProjectFields };
type TeamCheck = 'idle' | 'loading' | 'ready' | 'denied' | 'error';

const blankDraft: ProjectFields = { title: '', description: '', teamId: '', categoryId: '', startDate: '', deadline: '' };
const formId = (id?: number) => (id ? String(id) : 'new');
const fieldsFromProject = (project: ProjectDTO): ProjectFields => ({
  title: project.title,
  description: project.description,
  teamId: String(project.teamId),
  categoryId: String(project.categoryId),
  startDate: project.startDate,
  deadline: project.deadline,
});
const isStoredDraft = (value: Record<string, unknown> | undefined): value is StoredDraft =>
  Boolean(value && typeof value.title === 'string' && typeof value.description === 'string' && typeof value.teamId === 'string');
const isVersion = (value: unknown): value is number => typeof value === 'number' && Number.isSafeInteger(value) && value > 0;
const editableStatuses: ProjectStatus[] = ['DRAFT', 'APPROVED', 'IN_PROGRESS'];
const categoryName = (category: CategoryDTO, locale: Locale) => category[`name${locale === 'kk' ? 'Kk' : locale === 'ru' ? 'Ru' : 'En'}`];
const formatProjectDate = (value: string, locale: Locale) => {
  const [year, month, day] = value.split('-').map(Number);
  if (![year, month, day].every(Number.isFinite)) return value;
  return new Intl.DateTimeFormat(`${locale}-${locale === 'en' ? 'GB' : 'KZ'}`, { dateStyle: 'medium', timeZone: 'UTC' }).format(
    new Date(Date.UTC(year, month - 1, day, 12)),
  );
};
const validDate = (value: string) => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const parsed = new Date(`${value}T00:00:00Z`);
  return !Number.isNaN(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value;
};

export const ProjectForm = () => {
  const { id: rawId } = useParams();
  const id = rawId === undefined ? undefined : Number(rawId);
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, id);
  const navigate = useNavigate();
  const location = useLocation();
  const key = formId(id);
  const [readState, setReadState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [project, setProject] = useState<ProjectDTO>();
  const [team, setTeam] = useState<TeamDTO>();
  const [teams, setTeams] = useState<TeamDTO[]>([]);
  const [categories, setCategories] = useState<CategoryDTO[]>([]);
  const [draft, setDraft] = useState<ProjectFields>(blankDraft);
  const [draftOwner, setDraftOwner] = useState<number>();
  const [guard, setGuard] = useState<Guard>('none');
  const [submitted, setSubmitted] = useState<ProjectFields>();
  const [expectedVersion, setExpectedVersion] = useState<number>();
  const [serverReadback, setServerReadback] = useState<ProjectDTO>();
  const [teamCheck, setTeamCheck] = useState<TeamCheck>('idle');
  const [notice, setNotice] = useState<MessageKey>();
  const [validation, setValidation] = useState<MessageKey>();
  const [actionState, setActionState] = useState<State>('ready');
  const abortRef = useRef<AbortController | undefined>(undefined);
  const busyRef = useRef(false);
  const visibleKey = `${accountId}:${key}`;
  const visibleReadState = loadedKey === visibleKey ? readState : 'loading';
  const visibleDraft = draftOwner === accountId ? draft : blankDraft;
  const visibleGuard = draftOwner === accountId ? guard : 'none';
  const editing = id !== undefined;
  const actualLeader = role === 'STUDENT' && Boolean(team && team.leaderId === accountId && !team.closedAt);
  const projectEditable = Boolean(project && editableStatuses.includes(project.status));
  const serverCategory = serverReadback ? categories.find(category => category.id === serverReadback.categoryId) : undefined;
  const serverCategoryLabel = serverReadback
    ? serverCategory
      ? categoryName(serverCategory, locale)
      : `${message(locale, 'projectCurrentCategoryUnavailable')} (${serverReadback.categoryId})`
    : '';
  const hasLeaderTeam = teams.some(candidate => candidate.leaderId === accountId && !candidate.closedAt);
  const maySubmit =
    visibleReadState === 'ready' &&
    draftOwner === accountId &&
    actualLeader &&
    (!editing || projectEditable) &&
    (!editing || isVersion(expectedVersion)) &&
    visibleGuard === 'none' &&
    teamCheck === 'ready' &&
    actionState !== 'loading' &&
    !busyRef.current;
  const backTo =
    typeof (location.state as { from?: unknown } | null)?.from === 'string'
      ? (location.state as { from: string }).from
      : editing
        ? `/projects/${id}/overview`
        : '/projects';

  const persist = (next: ProjectFields, nextGuard: Guard = guard, version = expectedVersion, values = submitted) => {
    setDraft(next);
    setDraftOwner(accountId);
    setGuard(nextGuard);
    setExpectedVersion(version);
    setSubmitted(values);
    if (accountId)
      draftState.set(accountId, 'project-form', key, {
        ...next,
        guard: nextGuard,
        expectedVersion: version,
        submitted: values,
      });
  };

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const current = session.capture();
    setReadState('loading');
    setNotice(undefined);
    if (
      !Number.isSafeInteger(accountId) ||
      accountId < 1 ||
      role !== 'STUDENT' ||
      (id !== undefined && (!Number.isSafeInteger(id) || id < 1))
    ) {
      setLoadedKey(visibleKey);
      setReadState('denied');
      return;
    }
    try {
      const [activeCategories, projectData, ownTeams] = await Promise.all([
        projectApi.categories(controller.signal),
        editing ? projectApi.detail(id!, controller.signal) : Promise.resolve(undefined),
        editing ? Promise.resolve([] as TeamDTO[]) : teamApi.myTeams(),
      ]);
      if (!current() || controller.signal.aborted) return;
      let freshTeam: TeamDTO | undefined;
      if (projectData) {
        try {
          freshTeam = await teamApi.detail(projectData.teamId);
        } catch {
          freshTeam = undefined;
        }
        if (!current() || controller.signal.aborted) return;
      }
      setProject(projectData);
      setTeam(freshTeam);
      setTeams(ownTeams);
      setCategories(activeCategories);
      const savedValue = accountId ? draftState.get(accountId, 'project-form', key) : undefined;
      const saved = isStoredDraft(savedValue) ? savedValue : undefined;
      const savedVersion = saved?.expectedVersion;
      const savedHasBaseVersion = isVersion(savedVersion);
      const versionlessLegacyDraft = Boolean(editing && projectData && saved && !savedHasBaseVersion && saved.guard !== 'unknown-update');
      const loadedGuard: Guard = versionlessLegacyDraft ? 'conflict-update' : saved?.guard || 'none';
      const loadedVersion = saved ? (savedHasBaseVersion ? savedVersion : undefined) : editing ? projectData?.version : undefined;
      setServerReadback(
        saved?.guard === 'unknown-update' || saved?.guard === 'conflict-update' || versionlessLegacyDraft ? projectData : undefined,
      );
      const initialDraft = saved ?? (projectData ? fieldsFromProject(projectData) : blankDraft);
      setDraft(initialDraft);
      setDraftOwner(accountId);
      setGuard(loadedGuard);
      setExpectedVersion(loadedVersion);
      setSubmitted(saved?.submitted);
      if (!saved && accountId)
        draftState.set(accountId, 'project-form', key, { ...initialDraft, guard: 'none', expectedVersion: loadedVersion });
      setTeamCheck(editing ? (freshTeam && freshTeam.leaderId === accountId && !freshTeam.closedAt ? 'ready' : 'denied') : 'idle');
      setLoadedKey(visibleKey);
      setReadState('ready');
      if (loadedGuard === 'unknown-update' || loadedGuard === 'conflict-update')
        setNotice(loadedGuard === 'unknown-update' ? 'projectUnknownUpdate' : 'projectConflict');
      if (saved?.guard === 'unknown-create') setNotice('projectUnknownCreate');
      if (saved?.guard === 'conflict-create') setNotice('projectCreateConflict');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setLoadedKey(visibleKey);
      setReadState(requestState(error));
      setTeamCheck('error');
    }
  }, [accountId, role, id, editing, key, visibleKey, locale]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  useEffect(() => {
    if (editing || visibleReadState !== 'ready' || draftOwner !== accountId) return;
    const selectedId = Number(visibleDraft.teamId);
    if (!Number.isSafeInteger(selectedId) || selectedId < 1) {
      setTeam(undefined);
      setTeamCheck('idle');
      return;
    }
    let active = true;
    const current = session.current();
    setTeamCheck('loading');
    setTeam(undefined);
    teamApi
      .detail(selectedId)
      .then(selected => {
        if (!active || !current()) return;
        setTeam(selected);
        setTeamCheck(selected.leaderId === accountId && !selected.closedAt ? 'ready' : 'denied');
        if (selected.leaderId !== accountId || selected.closedAt) setNotice('projectTeamUnavailable');
        else if (guard === 'none') setNotice(undefined);
      })
      .catch(() => {
        if (active && current()) {
          setTeamCheck('error');
          setNotice('projectTeamUnavailable');
        }
      });
    return () => {
      active = false;
    };
  }, [accountId, editing, visibleReadState, draftOwner, visibleDraft.teamId]);

  const latest = async () => {
    if (!editing || !id || !accountId) return;
    const current = session.current();
    const controller = new AbortController();
    setServerReadback(undefined);
    setActionState('loading');
    try {
      const fresh = await projectApi.detail(id, controller.signal);
      if (!current()) return;
      let freshTeam: TeamDTO | undefined;
      try {
        freshTeam = await teamApi.detail(fresh.teamId);
      } catch {
        freshTeam = undefined;
      }
      if (!current()) return;
      setProject(fresh);
      setTeam(freshTeam);
      setServerReadback(fresh);
      setTeamCheck(freshTeam && freshTeam.leaderId === accountId && !freshTeam.closedAt ? 'ready' : 'denied');
      setNotice('projectCurrentVersion');
      setActionState('ready');
    } catch (error) {
      if (!current()) return;
      const state = requestState(error);
      setServerReadback(undefined);
      if (state === 'denied' || state === 'expired') {
        setProject(undefined);
        setTeam(undefined);
        setLoadedKey(visibleKey);
        setReadState(state);
        setTeamCheck('denied');
        setActionState('ready');
      } else setActionState(state);
    }
  };

  const changeField = (field: keyof ProjectFields, value: string) => {
    if (visibleGuard !== 'none') return;
    const next = { ...visibleDraft, [field]: value };
    persist(next);
    setValidation(undefined);
    setNotice(undefined);
    if (field === 'teamId') setTeamCheck(value ? 'loading' : 'idle');
  };

  const useCurrent = () => {
    if (!serverReadback) return;
    const currentFields = fieldsFromProject(serverReadback);
    persist(currentFields, 'none', serverReadback.version);
    setNotice(undefined);
    setActionState('ready');
    setServerReadback(undefined);
    if (accountId) draftState.delete(accountId, 'project-form', key);
  };

  const keepChanges = () => {
    if (!serverReadback || !actualLeader) return;
    const next = { ...visibleDraft };
    persist(next, 'none', serverReadback.version);
    setNotice('projectCurrentVersion');
    setActionState('ready');
    setServerReadback(undefined);
  };

  const resolveCreate = async () => {
    if (editing || !visibleDraft.teamId) return;
    setNotice(undefined);
    setGuard('none');
    persist(visibleDraft, 'none');
    setTeamCheck('loading');
    const current = session.current();
    try {
      const fresh = await teamApi.detail(Number(visibleDraft.teamId));
      if (!current()) return;
      setTeam(fresh);
      const leader = fresh.leaderId === accountId && !fresh.closedAt;
      setTeamCheck(leader ? 'ready' : 'denied');
      setNotice(leader ? undefined : 'projectTeamUnavailable');
    } catch {
      if (current()) {
        setTeamCheck('error');
        setNotice('projectTeamUnavailable');
      }
    }
  };

  const validateDraft = (): ProjectFields | undefined => {
    const normalized = { ...visibleDraft, title: visibleDraft.title.trim(), description: visibleDraft.description.trim() };
    if (!normalized.title || normalized.title.length > 200 || !normalized.description || normalized.description.length > 10000) {
      setValidation('required');
      return undefined;
    }
    if (!validDate(normalized.startDate) || !validDate(normalized.deadline)) {
      setValidation('projectDateInvalid');
      return undefined;
    }
    if (normalized.deadline < normalized.startDate) {
      setValidation('projectDateOrder');
      return undefined;
    }
    if (
      !normalized.categoryId ||
      (!categories.some(category => category.id === Number(normalized.categoryId)) && Number(normalized.categoryId) !== project?.categoryId)
    ) {
      setValidation('projectCategoryUnavailable');
      return undefined;
    }
    if (!editing && teamCheck !== 'ready') {
      setValidation('projectTeamUnavailable');
      return undefined;
    }
    setValidation(undefined);
    return normalized;
  };

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busyRef.current || !maySubmit || !accountId) return;
    const values = validateDraft();
    if (!values) return;
    const submitExpectedVersion = editing ? expectedVersion : undefined;
    if (editing && (!id || !project || !actualLeader || !projectEditable || !isVersion(submitExpectedVersion))) return;
    busyRef.current = true;
    setActionState('loading');
    setNotice(undefined);
    const current = session.current();
    try {
      const result = editing
        ? await projectApi.update(id!, {
            title: values.title,
            description: values.description,
            categoryId: Number(values.categoryId),
            startDate: values.startDate,
            deadline: values.deadline,
            expectedVersion: submitExpectedVersion!,
          } satisfies ProjectUpdateRequest)
        : await projectApi.create({
            title: values.title,
            description: values.description,
            teamId: Number(values.teamId),
            categoryId: Number(values.categoryId),
            startDate: values.startDate,
            deadline: values.deadline,
          });
      if (!current()) return;
      session.invalidateReads();
      draftState.delete(accountId, 'project-form', key);
      navigate(`/projects/${result.id}/overview`, { replace: true });
    } catch (error) {
      if (!current()) return;
      const failure = requestState(error, true);
      if (failure === 'unknown' && editing && id && project) {
        const submittedValues = values;
        persist(values, 'unknown-update', submitExpectedVersion, submittedValues);
        setNotice('projectUnknownUpdate');
        setActionState('ready');
        await latest();
      } else if (failure === 'unknown') {
        persist(values, 'unknown-create');
        setNotice('projectUnknownCreate');
        setActionState('ready');
      } else if (failure === 'conflict' && editing && id) {
        persist(values, 'conflict-update', submitExpectedVersion, values);
        setGuard('conflict-update');
        setNotice('projectConflict');
        setActionState('ready');
        await latest();
        setNotice('projectConflict');
      } else if (failure === 'conflict') {
        persist(values, 'conflict-create');
        setGuard('conflict-create');
        setNotice('projectCreateConflict');
        setActionState('ready');
      } else setActionState(failure);
    } finally {
      if (current()) busyRef.current = false;
    }
  };

  const guardNotice =
    visibleGuard === 'unknown-create'
      ? 'projectUnknownCreate'
      : visibleGuard === 'unknown-update'
        ? 'projectUnknownUpdate'
        : visibleGuard === 'conflict-create'
          ? 'projectCreateConflict'
          : visibleGuard === 'conflict-update'
            ? 'projectConflict'
            : notice;
  const title = editing ? message(locale, 'editProjectTitle') : message(locale, 'createProjectTitle');
  const currentCategoryMissing = project && !categories.some(category => category.id === project.categoryId);

  return (
    <section className="cf-page cf-project-form">
      <Link className="cf-project-breadcrumb" to={backTo}>
        {message(locale, 'projects')}
      </Link>
      <h1>{title}</h1>
      <RequestState
        state={visibleReadState}
        retry={() => {
          setReadState('loading');
          void load();
        }}
      />
      {visibleReadState === 'ready' && editing && !projectEditable && <p role="alert">{message(locale, 'projectReadOnly')}</p>}
      {visibleReadState === 'ready' && editing && teamCheck === 'denied' && <p role="alert">{message(locale, 'projectTeamUnavailable')}</p>}
      {visibleReadState === 'ready' && !editing && !hasLeaderTeam && <p role="status">{message(locale, 'projectNoLeaderTeams')}</p>}
      {visibleReadState === 'ready' && (!editing || projectEditable) && (
        <>
          <RequestState
            state={actionState}
            retry={() => {
              setActionState('ready');
              void load();
            }}
          />
          {guardNotice && (
            <div className="cf-project-notice" role={visibleGuard.startsWith('unknown') ? 'alert' : 'status'}>
              <p>{message(locale, guardNotice)}</p>
              {visibleGuard === 'unknown-create' && (
                <>
                  <Link to={`/projects?search=${encodeURIComponent(visibleDraft.title)}&teamId=${encodeURIComponent(visibleDraft.teamId)}`}>
                    {message(locale, 'projectReviewProjects')}
                  </Link>
                  <button type="button" disabled={teamCheck === 'loading'} onClick={() => void resolveCreate()}>
                    {message(locale, 'projectResolveUnknownCreate')}
                  </button>
                </>
              )}
              {(visibleGuard === 'unknown-update' || visibleGuard === 'conflict-update') && serverReadback && (
                <>
                  <section className="cf-project-conflict-values" aria-label={message(locale, 'projectCurrentVersion')}>
                    <h2>{message(locale, 'projectCurrentVersion')}</h2>
                    <dl>
                      <div>
                        <dt>{message(locale, 'projectTitle')}</dt>
                        <dd>{serverReadback.title}</dd>
                      </div>
                      <div>
                        <dt>{message(locale, 'description')}</dt>
                        <dd>{serverReadback.description}</dd>
                      </div>
                      <div>
                        <dt>{message(locale, 'projectCategory')}</dt>
                        <dd>{serverCategoryLabel}</dd>
                      </div>
                      <div>
                        <dt>{message(locale, 'projectStartDate')}</dt>
                        <dd>
                          <time dateTime={serverReadback.startDate}>{formatProjectDate(serverReadback.startDate, locale)}</time>
                        </dd>
                      </div>
                      <div>
                        <dt>{message(locale, 'projectDeadline')}</dt>
                        <dd>
                          <time dateTime={serverReadback.deadline}>{formatProjectDate(serverReadback.deadline, locale)}</time>
                        </dd>
                      </div>
                    </dl>
                  </section>
                  <button type="button" onClick={useCurrent}>
                    {message(locale, 'projectUseCurrent')}
                  </button>
                  <button type="button" disabled={!actualLeader} onClick={keepChanges}>
                    {message(locale, visibleGuard === 'unknown-update' ? 'projectResolveUnknownUpdate' : 'projectKeepChanges')}
                  </button>
                </>
              )}
              {visibleGuard === 'conflict-create' && (
                <button type="button" disabled={teamCheck === 'loading'} onClick={() => void resolveCreate()}>
                  {message(locale, 'projectConflictRetry')}
                </button>
              )}
            </div>
          )}
          {visibleGuard === 'none' && notice && (
            <p className="cf-project-notice" role="status">
              {message(locale, notice)}
            </p>
          )}
          {teamCheck === 'denied' && (
            <p className="cf-project-form-error" role="alert">
              {message(locale, 'projectTeamUnavailable')}
            </p>
          )}
          {validation && (
            <p className="cf-project-form-error" role="alert">
              {message(locale, validation)}
            </p>
          )}
          {visibleReadState === 'ready' && (editing ? actualLeader : hasLeaderTeam) && (
            <form onSubmit={submit}>
              <label htmlFor="cf-project-title">{message(locale, 'projectTitle')}</label>
              <input
                id="cf-project-title"
                value={visibleDraft.title}
                maxLength={200}
                required
                disabled={visibleGuard !== 'none'}
                onChange={event => changeField('title', event.target.value)}
              />
              <label htmlFor="cf-project-description">{message(locale, 'description')}</label>
              <textarea
                id="cf-project-description"
                value={visibleDraft.description}
                maxLength={10000}
                required
                disabled={visibleGuard !== 'none'}
                onChange={event => changeField('description', event.target.value)}
              />
              {!editing ? (
                <>
                  <label htmlFor="cf-project-team-select">{message(locale, 'projectTeam')}</label>
                  <select
                    id="cf-project-team-select"
                    value={visibleDraft.teamId}
                    required
                    disabled={visibleGuard !== 'none'}
                    onChange={event => changeField('teamId', event.target.value)}
                  >
                    <option value="">{message(locale, 'chooseTeam')}</option>
                    {teams
                      .filter(candidate => candidate.leaderId === accountId && !candidate.closedAt)
                      .map(candidate => (
                        <option key={candidate.id} value={candidate.id}>
                          {candidate.name}
                        </option>
                      ))}
                  </select>
                </>
              ) : (
                <>
                  <label>{message(locale, 'projectTeam')}</label>
                  <p>{team?.name || `${message(locale, 'projectTeam')} ${project?.teamId}`}</p>
                </>
              )}
              <label htmlFor="cf-project-category-select">{message(locale, 'projectCategory')}</label>
              <select
                id="cf-project-category-select"
                value={visibleDraft.categoryId}
                required
                disabled={visibleGuard !== 'none'}
                onChange={event => changeField('categoryId', event.target.value)}
              >
                <option value="">{message(locale, 'chooseCategory')}</option>
                {currentCategoryMissing && (
                  <option value={project!.categoryId}>
                    {message(locale, 'projectCurrentCategoryUnavailable')} ({project!.categoryId})
                  </option>
                )}
                {categories.map(category => (
                  <option key={category.id} value={category.id}>
                    {categoryName(category, locale)}
                  </option>
                ))}
              </select>
              <label htmlFor="cf-project-start-date">{message(locale, 'projectStartDate')}</label>
              <input
                id="cf-project-start-date"
                type="date"
                value={visibleDraft.startDate}
                required
                disabled={visibleGuard !== 'none'}
                onChange={event => changeField('startDate', event.target.value)}
              />
              <label htmlFor="cf-project-deadline">{message(locale, 'projectDeadline')}</label>
              <input
                id="cf-project-deadline"
                type="date"
                min={visibleDraft.startDate || undefined}
                value={visibleDraft.deadline}
                required
                disabled={visibleGuard !== 'none'}
                onChange={event => changeField('deadline', event.target.value)}
              />
              <div className="cf-project-actions">
                <button type="submit" className="cf-primary" disabled={!maySubmit}>
                  {actionState === 'loading' ? message(locale, 'saveBusy') : message(locale, editing ? 'saveProject' : 'createProject')}
                </button>
                <Link to={backTo}>{message(locale, 'cancel')}</Link>
              </div>
            </form>
          )}
        </>
      )}
    </section>
  );
};
