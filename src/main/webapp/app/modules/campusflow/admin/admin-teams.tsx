import React, { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, PageProjectSummaryDTO, ProjectSummaryDTO, TeamDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import { getAuthSessionIdentity } from 'app/shared/reducers/auth-session';
import { projectApi } from '../projects/project-api';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatDate, message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { replaceName, useAdminSession } from './admin-state';
import { adminApi } from './admin-api';
import { useModalFocus } from '../shared/use-modal-focus';
import './admin.scss';

type TeamDetail = {
  members: TeamMemberDTO[];
  projects: ProjectSummaryDTO[];
  rosterFailed: boolean;
  projectsFailed: boolean;
};

type PageMetadata = Pick<PageProjectSummaryDTO, 'page' | 'size' | 'totalElements' | 'totalPages'>;

const validMetadata = (page: PageProjectSummaryDTO, expectedPage: number): boolean =>
  Number.isInteger(page.page) &&
  page.page === expectedPage &&
  Number.isInteger(page.size) &&
  page.size > 0 &&
  Number.isInteger(page.totalElements) &&
  page.totalElements >= 0 &&
  Number.isInteger(page.totalPages) &&
  page.totalPages === Math.ceil(page.totalElements / page.size) &&
  Array.isArray(page.content) &&
  page.content.length <= page.size;

const sameMetadata = (left: PageMetadata, right: PageMetadata): boolean =>
  left.size === right.size && left.totalElements === right.totalElements && left.totalPages === right.totalPages;

const readAllTeamProjects = async (teamId: number, signal: AbortSignal): Promise<ProjectSummaryDTO[]> => {
  const first = await projectApi.list(0, { teamId }, signal);
  if (signal.aborted || !validMetadata(first, 0)) throw new Error('Invalid first project page');
  const expectedPages = first.totalPages;
  if (first.content.length !== Math.min(first.size, first.totalElements)) throw new Error('Incomplete first project page');
  const rows = [...first.content];
  for (let pageNumber = 1; pageNumber < expectedPages; pageNumber += 1) {
    const next = await projectApi.list(pageNumber, { teamId }, signal);
    if (signal.aborted || !validMetadata(next, pageNumber) || !sameMetadata(first, next)) throw new Error('Inconsistent project pages');
    const expectedRows = Math.min(first.size, first.totalElements - pageNumber * first.size);
    if (next.content.length !== expectedRows) throw new Error('Incomplete project page');
    rows.push(...next.content);
  }
  if (rows.length !== first.totalElements) throw new Error('Project count changed during preflight');
  const ids = new Set<number>();
  for (const item of rows) {
    if (!Number.isInteger(item.id) || item.id <= 0 || item.teamId !== teamId || ids.has(item.id)) throw new Error('Invalid project row');
    ids.add(item.id);
  }
  return rows;
};

const isConflict = (error: unknown): boolean =>
  Boolean(
    error && typeof error === 'object' && 'response' in error && (error as { response?: { status?: number } }).response?.status === 409,
  );

const isUnknownWrite = (error: unknown): boolean => {
  if (!error || typeof error !== 'object' || !('response' in error)) return true;
  const status = (error as { response?: { status?: number } }).response?.status;
  return status === undefined || status >= 500;
};

const projectStatusLabel = (locale: Locale, project: ProjectSummaryDTO): string =>
  message(locale, `projectStatus${project.status}` as MessageKey);

// eslint-disable-next-line complexity
export const AdminTeams = () => {
  const account = useAppSelector(state => state.authentication.account);
  const accountId = account.id;
  const role = account.role;
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useAdminSession(accountId);
  const identity = getAuthSessionIdentity();
  const ownerKey = `${accountId || ''}:${role || ''}:${identity.epoch}:${identity.token || ''}`;
  const [teams, setTeams] = useState<TeamDTO[]>([]);
  const [searchDraft, setSearchDraft] = useState('');
  const [submittedSearch, setSubmittedSearch] = useState('');
  const [listState, setListState] = useState<State>('loading');
  const [listOwner, setListOwner] = useState('');
  const [selectedTeam, setSelectedTeam] = useState<TeamDTO>();
  const [selectedOwner, setSelectedOwner] = useState('');
  const [detail, setDetail] = useState<TeamDetail>();
  const [detailState, setDetailState] = useState<State>('loading');
  const [confirming, setConfirming] = useState(false);
  const [writeBusy, setWriteBusy] = useState(false);
  const [readbackRequired, setReadbackRequired] = useState(false);
  const [notice, setNotice] = useState<MessageKey>();
  const closeDialogFocus = useModalFocus(confirming, () => setConfirming(false), writeBusy);
  const listGenerationRef = useRef(0);
  const detailGenerationRef = useRef(0);
  const writeGenerationRef = useRef(0);
  const readbackGenerationRef = useRef(0);
  const listControllerRef = useRef<AbortController | undefined>(undefined);
  const detailControllerRef = useRef<AbortController | undefined>(undefined);
  const readbackControllerRef = useRef<AbortController | undefined>(undefined);
  const busyRef = useRef(false);

  const listCurrent = (generation: number, owner: () => boolean, signal: AbortSignal) =>
    generation === listGenerationRef.current && owner() && !signal.aborted;
  const detailCurrent = (generation: number, owner: () => boolean, signal: AbortSignal) =>
    generation === detailGenerationRef.current && owner() && !signal.aborted;
  const writeCurrent = (generation: number, owner: () => boolean) => generation === writeGenerationRef.current && owner();

  const loadList = async (query: string): Promise<TeamDTO[] | undefined> => {
    listGenerationRef.current += 1;
    const generation = listGenerationRef.current;
    listControllerRef.current?.abort();
    const controller = new AbortController();
    listControllerRef.current = controller;
    const owner = session.owner();
    setListState('loading');
    setSubmittedSearch(query);
    setSearchDraft(query);
    try {
      const rows = await adminApi.teams(query, controller.signal);
      if (!listCurrent(generation, owner, controller.signal)) return undefined;
      setTeams(rows);
      setListOwner(ownerKey);
      setListState(rows.length ? 'ready' : 'empty');
      return rows;
    } catch (error) {
      if (listCurrent(generation, owner, controller.signal)) {
        setListOwner(ownerKey);
        setListState(requestState(error));
      }
      return undefined;
    }
  };

  const loadDetails = async (team: TeamDTO): Promise<void> => {
    detailGenerationRef.current += 1;
    const generation = detailGenerationRef.current;
    detailControllerRef.current?.abort();
    const controller = new AbortController();
    detailControllerRef.current = controller;
    const owner = session.owner();
    setSelectedTeam(team);
    setSelectedOwner(ownerKey);
    setDetail(undefined);
    setDetailState('loading');
    setConfirming(false);
    const projectsRead = readAllTeamProjects(team.id, controller.signal).then(
      projects => ({ projects, failed: false }),
      () => ({ projects: [] as ProjectSummaryDTO[], failed: true }),
    );
    const rosterRead = team.closedAt
      ? Promise.resolve({ members: [] as TeamMemberDTO[], failed: false })
      : adminApi.teamMembers(team.id, controller.signal).then(
          members => ({ members, failed: false }),
          () => ({ members: [] as TeamMemberDTO[], failed: true }),
        );
    const [projects, roster] = await Promise.all([projectsRead, rosterRead]);
    if (!detailCurrent(generation, owner, controller.signal)) return;
    setDetail({ members: roster.members, projects: projects.projects, rosterFailed: roster.failed, projectsFailed: projects.failed });
    setDetailState('ready');
  };

  const readTeamRow = async (teamId: number): Promise<TeamDTO> => {
    readbackGenerationRef.current += 1;
    const generation = readbackGenerationRef.current;
    readbackControllerRef.current?.abort();
    const controller = new AbortController();
    readbackControllerRef.current = controller;
    const owner = session.owner();
    const current = () => generation === readbackGenerationRef.current && owner() && !controller.signal.aborted;
    const rows = await adminApi.teams('', controller.signal);
    if (!current()) throw new Error('The current session changed');
    const row = rows.find(item => item.id === teamId);
    if (!row) throw new Error('The team was not returned by the admin list');
    setTeams(currentTeams =>
      currentTeams.some(item => item.id === teamId) ? currentTeams.map(item => (item.id === teamId ? row : item)) : currentTeams,
    );
    return row;
  };

  useEffect(() => {
    listGenerationRef.current += 1;
    detailGenerationRef.current += 1;
    writeGenerationRef.current += 1;
    readbackGenerationRef.current += 1;
    listControllerRef.current?.abort();
    detailControllerRef.current?.abort();
    readbackControllerRef.current?.abort();
    busyRef.current = false;
    setTeams([]);
    setListOwner('');
    setSearchDraft('');
    setSubmittedSearch('');
    setSelectedTeam(undefined);
    setSelectedOwner('');
    setDetail(undefined);
    setListState('loading');
    setDetailState('loading');
    setConfirming(false);
    setWriteBusy(false);
    setReadbackRequired(false);
    setNotice(undefined);
    if (role === 'ADMIN') void loadList('');
    else {
      setListOwner(ownerKey);
      setListState('denied');
    }
    return () => {
      listGenerationRef.current += 1;
      detailGenerationRef.current += 1;
      writeGenerationRef.current += 1;
      readbackGenerationRef.current += 1;
      listControllerRef.current?.abort();
      detailControllerRef.current?.abort();
      readbackControllerRef.current?.abort();
    };
    // The owner key covers account, role, access token, and session epoch.
  }, [ownerKey, role]);

  const visibleListState = listOwner === ownerKey ? listState : 'loading';
  const visibleSelectedTeam = selectedOwner === ownerKey ? selectedTeam : undefined;
  const visibleDetail = selectedOwner === ownerKey ? detail : undefined;
  const visibleDetailState = selectedOwner === ownerKey ? detailState : 'loading';
  const members = visibleDetail?.members || [];
  const projects = visibleDetail?.projects || [];
  const closed = Boolean(visibleSelectedTeam?.closedAt);
  const uniqueMembers = members.length === new Set(members.map(item => item.user.id)).size;
  const leaderRows = members.filter(item => item.role === 'LEADER');
  const rosterMatchesTeam =
    !visibleDetail?.rosterFailed &&
    members.every(item => item.teamId === visibleSelectedTeam?.id) &&
    uniqueMembers &&
    members.length === visibleSelectedTeam?.memberCount &&
    leaderRows.length === 1 &&
    leaderRows[0]?.user.id === visibleSelectedTeam?.leaderId;
  const hasSoleActiveLeader = rosterMatchesTeam && members.length === 1 && members[0]?.role === 'LEADER';
  const hasUnfinishedProjects = projects.some(item => item.status !== 'COMPLETED');
  const projectIntegrityReady = Boolean(visibleDetail && !visibleDetail.projectsFailed);
  const canClose = Boolean(
    role === 'ADMIN' &&
    visibleSelectedTeam &&
    !closed &&
    visibleDetailState === 'ready' &&
    visibleDetail &&
    !visibleDetail.rosterFailed &&
    projectIntegrityReady &&
    hasSoleActiveLeader &&
    !hasUnfinishedProjects &&
    !readbackRequired &&
    !writeBusy,
  );

  const openTeam = (team: TeamDTO) => {
    setNotice(undefined);
    setReadbackRequired(false);
    void loadDetails(team);
  };

  const search = (event: React.FormEvent) => {
    event.preventDefault();
    setNotice(undefined);
    void loadList(searchDraft.trim());
  };

  const readback = async (teamId: number, kind: 'success' | 'conflict' | 'unknown' | 'manual') => {
    const generation = writeGenerationRef.current;
    const owner = session.owner();
    try {
      const row = await readTeamRow(teamId);
      if (!writeCurrent(generation, owner)) return;
      setSelectedTeam(row);
      setSelectedOwner(ownerKey);
      setReadbackRequired(false);
      if (row.closedAt) {
        setNotice('adminTeamClosed');
        await loadDetails(row);
      } else {
        setNotice(kind === 'conflict' ? 'adminTeamEligibilityChanged' : 'adminTeamCloseNotApplied');
        await loadDetails(row);
      }
    } catch {
      if (!writeCurrent(generation, owner)) return;
      setReadbackRequired(true);
      setConfirming(false);
      setNotice(kind === 'unknown' ? 'adminTeamCloseUnknown' : 'adminTeamReadbackFailed');
    }
  };

  const beginClose = () => {
    if (!canClose || busyRef.current) return;
    setNotice(undefined);
    setConfirming(true);
  };

  const confirmClose = async () => {
    if (!canClose || !visibleSelectedTeam || busyRef.current) return;
    busyRef.current = true;
    setWriteBusy(true);
    setNotice(undefined);
    const generation = ++writeGenerationRef.current;
    const owner = session.owner();
    try {
      await adminApi.closeTeam(visibleSelectedTeam.id, visibleSelectedTeam.version);
      if (!writeCurrent(generation, owner)) return;
      await readback(visibleSelectedTeam.id, 'success');
    } catch (error) {
      if (!writeCurrent(generation, owner)) return;
      if (isConflict(error)) await readback(visibleSelectedTeam.id, 'conflict');
      else if (isUnknownWrite(error)) await readback(visibleSelectedTeam.id, 'unknown');
      else {
        setReadbackRequired(true);
        setNotice('adminTeamCloseFailed');
        setConfirming(false);
      }
    } finally {
      if (writeCurrent(generation, owner)) {
        busyRef.current = false;
        setWriteBusy(false);
      }
    }
  };

  const checkCurrentState = async () => {
    if (!visibleSelectedTeam || busyRef.current) return;
    busyRef.current = true;
    setWriteBusy(true);
    const generation = ++writeGenerationRef.current;
    await readback(visibleSelectedTeam.id, 'manual');
    if (generation === writeGenerationRef.current) {
      busyRef.current = false;
      setWriteBusy(false);
    }
  };

  const rosterProblem = visibleDetail?.rosterFailed
    ? 'adminTeamRosterFailed'
    : visibleDetail && !closed && !rosterMatchesTeam
      ? 'adminTeamRosterMismatch'
      : undefined;

  if (role !== 'ADMIN') return <RequestState state="denied" />;

  return (
    <section className="cf-page cf-admin cf-admin-teams">
      <header className="cf-admin-head">
        <h1>
          <CfIcon name="users" size={28} />
          {message(locale, 'adminTeams')}
        </h1>
      </header>

      {notice && (
        <p className="cf-admin-notice" role="status">
          {message(locale, notice)}
        </p>
      )}

      <form className="cf-admin-filters" onSubmit={search}>
        <label htmlFor="admin-team-search">{message(locale, 'adminTeamSearch')}</label>
        <input id="admin-team-search" value={searchDraft} onChange={event => setSearchDraft(event.target.value)} />
        <button className="cf-primary" type="submit" disabled={visibleListState === 'loading'}>
          {message(locale, 'search')}
        </button>
      </form>

      <RequestState state={visibleListState} emptyMessage="adminTeamNoResults" retry={() => void loadList(submittedSearch)} />
      {visibleListState === 'ready' && (
        <div className="cf-admin-table-wrap">
          <table>
            <thead>
              <tr>
                <th>{message(locale, 'adminTeamName')}</th>
                <th>{message(locale, 'adminTeamStatus')}</th>
                <th>{message(locale, 'adminActions')}</th>
              </tr>
            </thead>
            <tbody>
              {teams.map(team => (
                <tr key={team.id}>
                  <td>{team.name}</td>
                  <td>{message(locale, team.closedAt ? 'adminTeamClosedState' : 'adminTeamOpenState')}</td>
                  <td>
                    <button type="button" onClick={() => openTeam(team)}>
                      {replaceName(message(locale, 'adminTeamOpenNamed'), team.name)}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {visibleSelectedTeam && (
        <section className="cf-admin-team-detail" aria-labelledby="admin-team-detail-heading">
          <header className="cf-admin-team-detail-head">
            <div>
              <p className="cf-admin-team-eyebrow">{message(locale, closed ? 'adminTeamArchive' : 'adminTeamDetails')}</p>
              <h2 id="admin-team-detail-heading">{visibleSelectedTeam.name}</h2>
              {closed && visibleSelectedTeam.closedAt && (
                <p>{replaceName(message(locale, 'adminTeamClosedOn'), formatDate(visibleSelectedTeam.closedAt, locale))}</p>
              )}
            </div>
            {!closed && canClose && (
              <button ref={closeDialogFocus.triggerRef} className="cf-primary" type="button" onClick={beginClose}>
                {message(locale, 'adminTeamClose')}
              </button>
            )}
            {readbackRequired && (
              <button type="button" onClick={() => void checkCurrentState()} disabled={writeBusy}>
                {message(locale, 'adminTeamCheckState')}
              </button>
            )}
            {visibleDetailState === 'ready' &&
              !closed &&
              (visibleDetail?.projectsFailed || visibleDetail?.rosterFailed) &&
              !readbackRequired && (
                <button type="button" onClick={() => void checkCurrentState()} disabled={writeBusy}>
                  {message(locale, 'adminTeamReloadDetails')}
                </button>
              )}
          </header>

          {visibleDetailState === 'loading' && <RequestState state="loading" />}
          {visibleDetailState === 'ready' && (
            <div className="cf-admin-team-grid">
              {!closed && (
                <section aria-labelledby="admin-team-members-heading">
                  <h3 id="admin-team-members-heading">{message(locale, 'adminTeamMembers')}</h3>
                  {visibleDetail?.rosterFailed ? (
                    <p role="alert">{message(locale, 'adminTeamRosterFailed')}</p>
                  ) : members.length ? (
                    <ul className="cf-admin-team-list">
                      {members.map(item => (
                        <li key={item.id}>
                          <span>
                            {item.user.firstName} {item.user.lastName}
                          </span>
                          <span>{message(locale, item.role === 'LEADER' ? 'adminTeamLeaderRole' : 'adminTeamMemberRole')}</span>
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <p>{message(locale, 'adminTeamNoMembers')}</p>
                  )}
                  {rosterProblem && !visibleDetail?.rosterFailed && (
                    <p className="cf-admin-team-blocker">{message(locale, rosterProblem)}</p>
                  )}
                  {visibleDetail && !closed && rosterMatchesTeam && !hasSoleActiveLeader && (
                    <p className="cf-admin-team-blocker">{message(locale, 'adminTeamMustBeSoleMember')}</p>
                  )}
                </section>
              )}

              <section className="cf-admin-team-projects" aria-labelledby="admin-team-projects-heading">
                <h3 id="admin-team-projects-heading">{message(locale, closed ? 'adminTeamArchiveProjects' : 'adminTeamProjects')}</h3>
                {visibleDetail?.projectsFailed ? (
                  <p role="alert">{message(locale, 'adminTeamProjectsFailed')}</p>
                ) : projects.length ? (
                  <ul className="cf-admin-team-list">
                    {projects.map(project => (
                      <li key={project.id}>
                        {closed && project.status !== 'COMPLETED' ? (
                          <span>{project.title}</span>
                        ) : (
                          <Link to={`/projects/${project.id}/overview`}>{project.title}</Link>
                        )}
                        <span>{projectStatusLabel(locale, project)}</span>
                      </li>
                    ))}
                  </ul>
                ) : (
                  <p>{message(locale, 'adminTeamNoProjects')}</p>
                )}
                {visibleDetail?.projectsFailed && <p className="cf-admin-team-blocker">{message(locale, 'adminTeamClosureUnavailable')}</p>}
                {!closed && visibleDetail && !visibleDetail.projectsFailed && hasUnfinishedProjects && (
                  <p className="cf-admin-team-blocker">{message(locale, 'adminTeamUnfinishedProjects')}</p>
                )}
              </section>
            </div>
          )}

          {confirming && visibleSelectedTeam && !closed && (
            <div className="cf-admin-confirm-backdrop">
              <section
                ref={closeDialogFocus.dialogRef}
                className="cf-admin-confirm"
                role="dialog"
                aria-modal="true"
                aria-busy={writeBusy}
                aria-labelledby="admin-team-confirm-heading"
                tabIndex={-1}
              >
                <h3 id="admin-team-confirm-heading">{message(locale, 'adminTeamConfirmTitle')}</h3>
                <p>{message(locale, 'adminTeamConfirmText')}</p>
                <div className="cf-admin-buttons">
                  <button type="button" onClick={() => setConfirming(false)} disabled={writeBusy} data-modal-initial-focus>
                    {message(locale, 'cancel')}
                  </button>
                  <button className="cf-primary" type="button" onClick={() => void confirmClose()} disabled={writeBusy}>
                    {message(locale, 'adminTeamConfirmClose')}
                  </button>
                </div>
              </section>
            </div>
          )}
        </section>
      )}
    </section>
  );
};
