import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate, useParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import { getAuthSessionIdentity } from 'app/shared/reducers/auth-session';
import type { Locale, ProjectDTO, ProjectMemberDTO, ProjectStatus, ProjectSummaryDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatLocalDate, message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { teamApi } from '../teams/team-api';
import { useTeamSession } from '../teams/team-session';
import { TaskBoard } from '../tasks/task-board';
import { MilestoneTimeline } from '../milestones';
import { EvaluationTab } from '../evaluation/evaluation-tab';
import { InitialReviewActions } from '../mentor';
import { AttachmentPanel } from '../attachments';
import { DiscussionTab } from '../discussion';
import { AssistantTab } from '../assistant/assistant-tab';
import { MentorAiBriefCard } from '../assistant/mentor-ai-brief-card';
import { projectApi } from './project-api';
import { ProjectLifecycle } from './project-lifecycle';
import { ProjectDelete } from './project-delete';
import { ProjectMembers, effectiveProjectMembers } from './project-members';
import { ProjectOverview } from './project-overview';
import { ShowcasePanel } from '../showcase/showcase-panel';
import { TeamContributionPanel } from './team-contribution-panel';
import { ProjectConsultations } from '../calendar/project-consultations';
import './projects.scss';

const tabs = ['overview', 'tasks', 'milestones', 'members', 'files', 'discussion', 'evaluation', 'assistant'] as const;
type ProjectTab = (typeof tabs)[number];
const headHiddenTabs: ProjectTab[] = ['discussion', 'files', 'assistant'];
const editableStatuses: ProjectStatus[] = ['DRAFT', 'APPROVED', 'IN_PROGRESS'];
const tabLabel = (tab: ProjectTab, locale: Locale) => message(locale, `project${tab[0].toUpperCase()}${tab.slice(1)}Tab` as MessageKey);
const tabUnavailableMessage = (tab: ProjectTab, locale: Locale) =>
  message(locale, `project${tab[0].toUpperCase()}${tab.slice(1)}Unavailable` as MessageKey);
const mayUploadProjectAttachment = (
  project: ProjectDTO | undefined,
  role: string | undefined,
  accountId: number | undefined,
  teamRosterState: State,
  projectMembersState: State,
  teamMembers: TeamMemberDTO[] | undefined,
  projectMembers: ProjectMemberDTO[] | undefined,
): boolean => {
  if (!project || project.status === 'REVIEW' || project.status === 'COMPLETED' || teamRosterState !== 'ready') return false;
  if (role === 'ADMIN') return true;
  if (role === 'MENTOR') return accountId === project.mentorId;
  return (
    role === 'STUDENT' &&
    projectMembersState === 'ready' &&
    Boolean(teamMembers && projectMembers && effectiveProjectMembers(projectMembers, teamMembers).some(member => member.id === accountId))
  );
};

export const ProjectRedirect = () => {
  const { id: rawId } = useParams();
  const id = Number(rawId);
  return Number.isSafeInteger(id) && id > 0 ? <Navigate to={`/projects/${id}/overview`} replace /> : <RequestState state="denied" />;
};

export const ProjectWorkspace = () => {
  const { id: rawId, tab: rawTab } = useParams();
  const id = Number(rawId);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const authentication = useAppSelector(state => state.authentication);
  const accountId = authentication.account.id;
  const role = authentication.account.role;
  const authSessionIdentity = getAuthSessionIdentity();
  const session = useTeamSession(accountId, id);
  const location = useLocation();
  const navigate = useNavigate();
  const tab = rawTab as ProjectTab;
  const [project, setProject] = useState<ProjectDTO>();
  const [isLeader, setIsLeader] = useState(false);
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [reloadGeneration, setReloadGeneration] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const pageKey = `${accountId}:${id}`;
  const visibleState = loadedKey === pageKey ? state : 'loading';
  const visibleTabs = tabs.filter(item => role !== 'HEAD' || !headHiddenTabs.includes(item));
  const currentTab = visibleTabs.includes(tab) ? tab : undefined;
  const [summary, setSummary] = useState<ProjectSummaryDTO>();
  const [teamMembers, setTeamMembers] = useState<TeamMemberDTO[]>();
  const [teamRosterState, setTeamRosterState] = useState<State>('loading');
  const [projectMembers, setProjectMembers] = useState<ProjectMemberDTO[]>();
  const [projectMembersState, setProjectMembersState] = useState<State>('loading');
  const [membershipNotice, setMembershipNotice] = useState<{ accountId?: number; projectId: number; messageKey: MessageKey }>();
  const backToCandidate = (location.state as { from?: unknown } | null)?.from;
  const backTo =
    typeof backToCandidate === 'string' && backToCandidate.startsWith('/projects') && !backToCandidate.startsWith(`/projects/${id}/`)
      ? backToCandidate
      : '/projects';

  const load = useCallback(async () => {
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    const current = session.capture();
    setState('loading');
    if (!Number.isSafeInteger(id) || id < 1 || !currentTab) return;
    try {
      const [next, nextSummary] = await Promise.all([projectApi.detail(id, controller.signal), projectApi.summary(id, controller.signal)]);
      if (!current() || controller.signal.aborted) return;
      setProject(next);
      setSummary(nextSummary);
      setLoadedKey(pageKey);
      setState('ready');
      setTeamMembers(undefined);
      setProjectMembers(undefined);
      setTeamRosterState('loading');
      setProjectMembersState('loading');
      setIsLeader(false);
      const [rosterResult, membersResult] = await Promise.allSettled([
        teamApi.members(next.teamId),
        projectApi.members(id, controller.signal),
      ]);
      if (!current() || controller.signal.aborted) return;
      if (rosterResult.status === 'fulfilled') {
        setTeamMembers(rosterResult.value);
        setTeamRosterState('ready');
        setIsLeader(role === 'STUDENT' && rosterResult.value.some(member => member.role === 'LEADER' && member.user.id === accountId));
      } else {
        setTeamRosterState(requestState(rosterResult.reason));
      }
      if (membersResult.status === 'fulfilled') {
        setProjectMembers(membersResult.value);
        setProjectMembersState('ready');
      } else {
        setProjectMembersState(requestState(membersResult.reason));
      }
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setProject(undefined);
      setSummary(undefined);
      setTeamMembers(undefined);
      setProjectMembers(undefined);
      setTeamRosterState(requestState(error));
      setProjectMembersState(requestState(error));
      setIsLeader(false);
      setLoadedKey(pageKey);
      setState(requestState(error));
    }
  }, [accountId, id, role, currentTab, pageKey, reloadGeneration]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  useEffect(() => {
    setMembershipNotice(undefined);
  }, [pageKey]);

  if (!Number.isSafeInteger(id) || id < 1)
    return (
      <section className="cf-page cf-project-workspace">
        <RequestState state="denied" />
      </section>
    );
  if (!currentTab) return <Navigate to={`/projects/${id}/overview`} replace />;

  const status = project ? message(locale, `projectStatus${project.status}` as MessageKey) : '';
  const canEdit = role === 'STUDENT' && isLeader && project && editableStatuses.includes(project.status);
  const attachmentCanWrite = mayUploadProjectAttachment(
    project,
    role,
    accountId,
    teamRosterState,
    projectMembersState,
    teamMembers,
    projectMembers,
  );
  const changeTab = (value: string) => {
    if (visibleTabs.includes(value as ProjectTab)) navigate(`/projects/${id}/${value}`);
  };

  return (
    <section className="cf-page cf-project-workspace">
      <Link className="cf-project-breadcrumb" to={backTo}>
        {message(locale, 'projects')}
      </Link>
      <header className="cf-project-head">
        <div>
          <p className="cf-eyebrow">{visibleState === 'ready' && summary ? summary.teamName : message(locale, 'projects')}</p>
          <h1>{visibleState === 'ready' && project ? project.title : message(locale, 'projects')}</h1>
          {visibleState === 'ready' && project && <p className="cf-project-head-description">{project.description}</p>}
        </div>
        {visibleState === 'ready' && project && <span className="cf-project-head-status">{status}</span>}
        {visibleState === 'ready' && project && (
          <Link className="cf-secondary" to={`/projects/${id}/defense-sheet`}>
            {message(locale, 'defenseSheetOpen')}
          </Link>
        )}
        {visibleState === 'ready' && canEdit && (
          <Link className="cf-primary" to={`/projects/${id}/edit`} state={{ from: `${location.pathname}${location.search}` }}>
            {message(locale, 'projectEdit')}
          </Link>
        )}
      </header>
      <nav className="cf-project-tabs" aria-label={message(locale, 'projectTabNavigation')}>
        {visibleTabs.map(item => (
          <Link key={item} to={`/projects/${id}/${item}`} state={location.state} aria-current={item === currentTab ? 'page' : undefined}>
            {tabLabel(item, locale)}
          </Link>
        ))}
      </nav>
      <label className="cf-project-tab-select" htmlFor="cf-project-tab-select">
        {message(locale, 'projectTabSelect')}
        <select id="cf-project-tab-select" value={currentTab} onChange={event => changeTab(event.target.value)}>
          {visibleTabs.map(item => (
            <option key={item} value={item}>
              {tabLabel(item, locale)}
            </option>
          ))}
        </select>
      </label>
      <RequestState state={visibleState} retry={() => setReloadGeneration(value => value + 1)} />
      {membershipNotice && accountId !== undefined && membershipNotice.accountId === accountId && membershipNotice.projectId === id && (
        <p role="status">{message(locale, membershipNotice.messageKey)}</p>
      )}
      {visibleState === 'ready' && project && summary && currentTab === 'overview' && (
        <section className="cf-project-overview" aria-labelledby="cf-project-overview-heading">
          <h2 id="cf-project-overview-heading">{tabLabel('overview', locale)}</h2>
          <ProjectOverview
            project={project}
            summary={summary}
            participants={
              teamRosterState === 'ready' && projectMembersState === 'ready' && teamMembers && projectMembers
                ? effectiveProjectMembers(projectMembers, teamMembers)
                : undefined
            }
            participantsState={teamRosterState !== 'ready' ? teamRosterState : projectMembersState}
          />
          <dl className="cf-project-facts">
            <div>
              <dt>{message(locale, 'projectTeam')}</dt>
              <dd>{summary.teamName}</dd>
            </div>
            <div>
              <dt>{message(locale, 'projectStartDateLabel')}</dt>
              <dd>
                <time dateTime={project.startDate}>{formatLocalDate(project.startDate, locale)}</time>
              </dd>
            </div>
          </dl>
          <div className="cf-project-progress">
            <label htmlFor="cf-project-progress">{message(locale, 'projectProgress')}</label>
            <progress id="cf-project-progress" max={100} value={summary.progressPercent} />
            <span>{message(locale, 'projectProgressValue').replace('{value}', String(summary.progressPercent))}</span>
          </div>
          <TeamContributionPanel projectId={project.id} role={role} isLeader={isLeader} />
          {role === 'MENTOR' && accountId !== undefined && accountId === project.mentorId && (
            <MentorAiBriefCard key={`mentor-brief:${accountId}:${project.id}:${authSessionIdentity.epoch}`} project={project} collapsible />
          )}
          <ShowcasePanel projectId={project.id} status={project.status} role={role} isLeader={role === 'STUDENT' && isLeader} />
          <ProjectConsultations projectId={project.id} role={role} isLeader={isLeader} />
          <ProjectLifecycle project={project} isLeader={role === 'STUDENT' && isLeader} onChanged={load} />
          <ProjectDelete
            key={`${accountId}:${project.id}:${authSessionIdentity.epoch}`}
            project={project}
            isLeader={role === 'STUDENT' && isLeader}
            onChanged={load}
          />
          {role === 'MENTOR' && accountId === project.mentorId && project.status === 'SUBMITTED' && (
            <InitialReviewActions project={project} onChanged={load} />
          )}
        </section>
      )}
      {visibleState === 'ready' && project && currentTab === 'tasks' && (
        <TaskBoard
          project={project}
          canWrite={
            role === 'STUDENT' &&
            editableStatuses.includes(project.status) &&
            teamRosterState === 'ready' &&
            projectMembersState === 'ready' &&
            Boolean(
              teamMembers && projectMembers && effectiveProjectMembers(projectMembers, teamMembers).some(member => member.id === accountId),
            )
          }
          canWriteAttachments={attachmentCanWrite}
          isLeader={role === 'STUDENT' && isLeader}
          participants={
            teamRosterState === 'ready' && projectMembersState === 'ready' && teamMembers && projectMembers
              ? effectiveProjectMembers(projectMembers, teamMembers)
              : []
          }
          onChanged={() => void load()}
        />
      )}
      {visibleState === 'ready' && project && currentTab === 'members' && (
        <ProjectMembers
          project={project}
          isLeader={role === 'STUDENT' && isLeader}
          teamMembers={teamMembers}
          rosterState={teamRosterState}
          onMemberRemoved={() => setMembershipNotice({ accountId, projectId: id, messageKey: 'projectMemberRemoved' })}
          onChanged={load}
        />
      )}
      {visibleState === 'ready' && project && currentTab === 'milestones' && (
        <MilestoneTimeline
          project={project}
          isLeader={role === 'STUDENT' && isLeader}
          onChanged={() => void load()}
          milestoneIdQuery={location.search}
        />
      )}
      {visibleState === 'ready' && project && currentTab === 'evaluation' && (
        <EvaluationTab project={project} onChanged={() => void load()} />
      )}
      {visibleState === 'ready' && project && currentTab === 'files' && (
        <AttachmentPanel project={project} canWrite={attachmentCanWrite} onChanged={() => void load()} />
      )}
      {visibleState === 'ready' && project && currentTab === 'discussion' && (
        <DiscussionTab project={project} onChanged={() => void load()} />
      )}
      {visibleState === 'ready' && project && currentTab === 'assistant' && (
        <AssistantTab
          key={`${accountId}:${project.id}:${authSessionIdentity.epoch}:${authSessionIdentity.token || ''}`}
          project={project}
        />
      )}
      {visibleState === 'ready' &&
        project &&
        currentTab !== 'overview' &&
        currentTab !== 'tasks' &&
        currentTab !== 'members' &&
        currentTab !== 'milestones' &&
        currentTab !== 'files' &&
        currentTab !== 'discussion' &&
        currentTab !== 'evaluation' &&
        currentTab !== 'assistant' && (
          <section className="cf-project-unavailable">
            <h2>{tabLabel(currentTab, locale)}</h2>
            <p>{tabUnavailableMessage(currentTab, locale)}</p>
          </section>
        )}
    </section>
  );
};
