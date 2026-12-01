import React, { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type {
  AdminDashboardDTO,
  DashboardDTO,
  HeadDashboardDTO,
  Locale,
  MentorDashboardDTO,
  MentorProjectHealthDTO,
  ProjectSummaryDTO,
  StudentDashboardDTO,
  TaskDTO,
} from 'app/shared/api/campusflow';
import { getAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import { projectApi } from '../projects/project-api';
import { EmbeddedMyTasks } from '../tasks/my-tasks';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatDate, formatLocalDate, formatNumber, message, type MessageKey } from '../shared/locale';
import { useTeamSession } from '../teams/team-session';
import { RequestState } from '../shell/request-state';
import { dashboardApi } from './dashboard-api';
import { loadMentorOverview, loadStudentOverview, type MentorOverviewData, type StudentOverviewData } from './overview-data';
import './dashboard.scss';

const titleKeys: Record<DashboardDTO['role'], MessageKey> = {
  STUDENT: 'dashboardStudentTitle',
  MENTOR: 'dashboardMentorTitle',
  ADMIN: 'dashboardAdminTitle',
  HEAD: 'dashboardHeadTitle',
};

const Metric = ({ label, value, to }: { label: MessageKey; value: number; to?: string }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const body = (
    <>
      <span>{message(locale, label)}</span>
      <strong>{formatNumber(value, locale)}</strong>
    </>
  );
  return to ? (
    <Link className="cf-dashboard-metric" to={to}>
      {body}
    </Link>
  ) : (
    <div className="cf-dashboard-metric">{body}</div>
  );
};

const TaskRow = ({ task, project }: { task: TaskDTO; project: ProjectSummaryDTO }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return (
    <li className="cf-dashboard-task">
      <span className="cf-dashboard-task-number" aria-hidden="true" />
      <div>
        <Link to={`/projects/${task.projectId}/tasks?task=${task.id}`}>{task.title}</Link>
        <p>{`${project.title} · ${project.teamName}`}</p>
      </div>
      <span className={`cf-dashboard-status cf-dashboard-status-${task.status.toLowerCase()}`}>
        {message(locale, `taskStatus${task.status}` as MessageKey)}
      </span>
      <time dateTime={task.deadline}>{formatLocalDate(task.deadline, locale)}</time>
    </li>
  );
};

const StudentProjects = ({ projects }: { projects: ProjectSummaryDTO[] }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return (
    <section className="cf-dashboard-section cf-dashboard-project-list" aria-labelledby="cf-dashboard-my-projects-heading">
      <h2 id="cf-dashboard-my-projects-heading">{message(locale, 'dashboardMyProjects')}</h2>
      {projects.length > 0 ? (
        <ol className="cf-dashboard-projects">
          {projects.map(project => (
            <li key={project.id}>
              <Link to={`/projects/${project.id}/overview`}>{project.title}</Link>
              <p>{project.teamName}</p>
              <span className={`cf-dashboard-status cf-dashboard-status-${project.status.toLowerCase()}`}>
                {message(locale, `projectStatus${project.status}` as MessageKey)}
              </span>
              <time dateTime={project.deadline}>{formatLocalDate(project.deadline, locale)}</time>
            </li>
          ))}
        </ol>
      ) : (
        <p className="cf-dashboard-empty">{message(locale, 'dashboardNoMyProjects')}</p>
      )}
      <Link className="cf-dashboard-all-link" to="/projects">
        {message(locale, 'dashboardViewAllProjects')}
      </Link>
    </section>
  );
};

const StudentDashboard = ({
  data,
  projects,
  overview,
}: {
  data: StudentDashboardDTO;
  projects: Map<number, ProjectSummaryDTO>;
  overview: StudentOverviewData;
}) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return (
    <>
      <div className="cf-dashboard-metrics cf-dashboard-student-metrics">
        <Metric label="dashboardProjects" value={data.projectCount} to="/projects" />
        <Metric label="dashboardMyTasks" value={data.myTaskCount} to="/my-tasks" />
        <Metric label="dashboardLeaderReviews" value={data.leaderReviewCount} to="/leader/task-reviews" />
        <Metric label="dashboardCompletedTasks" value={overview.completedTaskCount} to="/my-tasks?status=DONE" />
        <Metric label="dashboardOverdueTasks" value={overview.overdueTaskCount} />
      </div>
      <div className="cf-dashboard-student-columns">
        <StudentProjects projects={overview.projects} />
        <div className="cf-dashboard-student-side">
          <section className="cf-dashboard-section cf-dashboard-due" aria-labelledby="cf-dashboard-due-heading">
            <h2 id="cf-dashboard-due-heading">{message(locale, 'dashboardUpcomingTasks')}</h2>
            {data.dueSoonTasks.length > 0 ? (
              <ol className="cf-dashboard-task-list">
                {data.dueSoonTasks.map(task => {
                  const project = projects.get(task.projectId);
                  return project ? <TaskRow key={task.id} task={task} project={project} /> : null;
                })}
              </ol>
            ) : (
              <p className="cf-dashboard-empty">{message(locale, 'dashboardNoUpcomingTasks')}</p>
            )}
          </section>
          <section className="cf-dashboard-section cf-dashboard-feedback" aria-labelledby="cf-dashboard-feedback-heading">
            <h2 id="cf-dashboard-feedback-heading">{message(locale, 'dashboardRecentFeedback')}</h2>
            {data.recentFeedback.length > 0 ? (
              <ol className="cf-dashboard-feedback-list">
                {data.recentFeedback.map(item => {
                  const project = projects.get(item.projectId);
                  return (
                    <li key={item.id}>
                      <Link to={`/projects/${item.projectId}/discussion`}>{project?.title || message(locale, 'dashboardProject')}</Link>
                      <p>{item.text}</p>
                      <small>
                        {item.mentor.firstName} {item.mentor.lastName} · {formatDate(item.createdAt, locale)}
                      </small>
                    </li>
                  );
                })}
              </ol>
            ) : (
              <p className="cf-dashboard-empty">{message(locale, 'dashboardNoFeedback')}</p>
            )}
          </section>
        </div>
      </div>
      <EmbeddedMyTasks />
    </>
  );
};

const MentorProjectList = ({
  heading,
  projects,
  emptyMessage,
  to,
}: {
  heading: MessageKey;
  projects: MentorProjectHealthDTO[];
  emptyMessage: MessageKey;
  to: (project: MentorProjectHealthDTO) => string;
}) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const headingId = `cf-${heading}`;
  return (
    <section className="cf-dashboard-section cf-dashboard-mentor-list" aria-labelledby={headingId}>
      <h2 id={headingId}>{message(locale, heading)}</h2>
      {projects.length ? (
        <ol className="cf-dashboard-projects">
          {projects.map(project => (
            <li key={project.projectId}>
              <Link to={to(project)}>{project.title}</Link>
              <p>{project.teamName}</p>
              <span className={`cf-dashboard-status cf-dashboard-status-${project.status.toLowerCase()}`}>
                {message(locale, `projectStatus${project.status}` as MessageKey)}
              </span>
              <time dateTime={project.deadline}>{formatLocalDate(project.deadline, locale)}</time>
            </li>
          ))}
        </ol>
      ) : (
        <p className="cf-dashboard-empty">{message(locale, emptyMessage)}</p>
      )}
      <Link className="cf-dashboard-all-link" to="/mentor/reviews">
        {message(locale, 'dashboardOpenReviewQueue')}
      </Link>
    </section>
  );
};

const MentorDashboard = ({ data, overview }: { data: MentorDashboardDTO; overview: MentorOverviewData }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return (
    <>
      <div className="cf-dashboard-metrics">
        <Metric label="dashboardAssignedProjects" value={data.assignedCount} to="/mentor/projects" />
        <Metric label="dashboardActiveProjects" value={data.activeCount} to="/mentor/projects" />
        <Metric label="dashboardSubmittedProjects" value={data.submittedCount} to="/mentor/reviews" />
        <Metric label="dashboardFinalReviews" value={data.reviewCount} to="/mentor/reviews" />
        <Metric label="dashboardCompletedProjects" value={data.completedCount} to="/mentor/projects" />
        <Metric label="dashboardProblemProjects" value={data.problemCount} to="/mentor/analytics" />
        <Metric label="dashboardOverdueProjects" value={data.overdueCount} to="/mentor/analytics" />
      </div>
      <div className="cf-dashboard-mentor-queues">
        <MentorProjectList
          heading="dashboardSubmittedProjects"
          projects={overview.submittedProjects}
          emptyMessage="empty"
          to={project => `/projects/${project.projectId}/overview`}
        />
        <MentorProjectList
          heading="dashboardFinalReviews"
          projects={overview.reviewProjects}
          emptyMessage="empty"
          to={project => `/projects/${project.projectId}/evaluation`}
        />
      </div>
      <section className="cf-dashboard-section cf-dashboard-watch" aria-labelledby="cf-dashboard-watch-heading">
        <h2 id="cf-dashboard-watch-heading">{message(locale, 'dashboardProjectsToWatch')}</h2>
        {overview.projectsToWatch.length ? (
          <ol className="cf-dashboard-projects">
            {overview.projectsToWatch.map(project => (
              <li key={project.projectId}>
                <Link to={`/projects/${project.projectId}/overview`}>{project.title}</Link>
                <p>{project.teamName}</p>
                <span className={`cf-dashboard-status cf-dashboard-status-${project.status.toLowerCase()}`}>
                  {message(locale, `projectStatus${project.status}` as MessageKey)}
                </span>
                <time dateTime={project.deadline}>{formatLocalDate(project.deadline, locale)}</time>
                {project.riskReasons.length > 0 && (
                  <small>{project.riskReasons.map(reason => message(locale, `mentorRisk${reason}` as MessageKey)).join(' · ')}</small>
                )}
              </li>
            ))}
          </ol>
        ) : (
          <p className="cf-dashboard-empty">{message(locale, 'dashboardNoProjectsToWatch')}</p>
        )}
        <Link className="cf-dashboard-all-link" to="/mentor/analytics">
          {message(locale, 'dashboardOpenAnalytics')}
        </Link>
      </section>
    </>
  );
};

const AdminDashboard = ({ data }: { data: AdminDashboardDTO }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const userLabels: Record<'STUDENT' | 'MENTOR' | 'ADMIN', MessageKey> = {
    STUDENT: 'dashboardStudents',
    MENTOR: 'dashboardMentors',
    ADMIN: 'dashboardAdministrators',
  };
  const projectLabels: Record<keyof AdminDashboardDTO['projectCounts'], MessageKey> = {
    DRAFT: 'projectStatusDRAFT',
    SUBMITTED: 'projectStatusSUBMITTED',
    APPROVED: 'projectStatusAPPROVED',
    REJECTED: 'projectStatusREJECTED',
    IN_PROGRESS: 'projectStatusIN_PROGRESS',
    REVIEW: 'projectStatusREVIEW',
    COMPLETED: 'projectStatusCOMPLETED',
  };
  return (
    <>
      <div className="cf-dashboard-metrics cf-dashboard-admin-users">
        {(Object.keys(userLabels) as (keyof AdminDashboardDTO['userCounts'])[]).map(role => (
          <Metric key={role} label={userLabels[role]} value={data.userCounts[role]} to="/admin/users" />
        ))}
        <Metric label="dashboardBlockedUsers" value={data.blockedUserCount} to="/admin/users" />
        <Metric label="dashboardUnassignedSubmissions" value={data.unassignedSubmissionCount} to="/admin/projects" />
      </div>
      <section className="cf-dashboard-section cf-dashboard-project-counts" aria-labelledby="cf-dashboard-projects-heading">
        <h2 id="cf-dashboard-projects-heading">{message(locale, 'dashboardProjectsByStatus')}</h2>
        <div className="cf-dashboard-metrics">
          {(Object.keys(projectLabels) as (keyof AdminDashboardDTO['projectCounts'])[]).map(status => (
            <Metric key={status} label={projectLabels[status]} value={data.projectCounts[status]} to="/admin/projects" />
          ))}
        </div>
      </section>
    </>
  );
};

const HeadDashboard = ({ data }: { data: HeadDashboardDTO }) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const projectLabels: Record<keyof HeadDashboardDTO['projectCounts'], MessageKey> = {
    DRAFT: 'projectStatusDRAFT',
    SUBMITTED: 'projectStatusSUBMITTED',
    APPROVED: 'projectStatusAPPROVED',
    REJECTED: 'projectStatusREJECTED',
    IN_PROGRESS: 'projectStatusIN_PROGRESS',
    REVIEW: 'projectStatusREVIEW',
    COMPLETED: 'projectStatusCOMPLETED',
  };
  return (
    <>
      <div className="cf-dashboard-metrics">
        <Metric label="dashboardProblemProjects" value={data.problemCount} to="/projects" />
        <Metric label="dashboardOverdueProjects" value={data.overdueCount} to="/projects" />
      </div>
      <section className="cf-dashboard-section cf-dashboard-project-counts" aria-labelledby="cf-dashboard-projects-heading">
        <h2 id="cf-dashboard-projects-heading">{message(locale, 'dashboardProjectsByStatus')}</h2>
        <div className="cf-dashboard-metrics">
          {(Object.keys(projectLabels) as (keyof HeadDashboardDTO['projectCounts'])[]).map(status => (
            <Metric key={status} label={projectLabels[status]} value={data.projectCounts[status]} to={`/projects?status=${status}`} />
          ))}
        </div>
      </section>
    </>
  );
};

type DashboardOverview = { role: 'STUDENT'; data: StudentOverviewData } | { role: 'MENTOR'; data: MentorOverviewData };

const DashboardContent = ({
  data,
  projects,
  overview,
}: {
  data: DashboardDTO;
  projects: Map<number, ProjectSummaryDTO>;
  overview?: DashboardOverview;
}) => {
  if (data.role === 'STUDENT' && overview?.role === 'STUDENT')
    return <StudentDashboard data={data} projects={projects} overview={overview.data} />;
  if (data.role === 'MENTOR' && overview?.role === 'MENTOR') return <MentorDashboard data={data} overview={overview.data} />;
  if (data.role === 'ADMIN') return <AdminDashboard data={data} />;
  if (data.role === 'HEAD') return <HeadDashboard data={data} />;
  return null;
};

export const DashboardPage = () => {
  const account = useAppSelector(state => state.authentication.account);
  const accountId = account.id;
  const role = account.role;
  const sessionEpoch = getAuthSessionEpoch();
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, 0);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [data, setData] = useState<DashboardDTO>();
  const [overview, setOverview] = useState<DashboardOverview>();
  const [projects, setProjects] = useState<Map<number, ProjectSummaryDTO>>(new Map());
  const [retry, setRetry] = useState(0);
  const viewKey = `${accountId ?? ''}:${role ?? ''}:${sessionEpoch}`;
  const visibleState = loadedKey === viewKey ? state : 'loading';
  const visibleData = loadedKey === viewKey ? data : undefined;
  const visibleProjects = loadedKey === viewKey ? projects : new Map<number, ProjectSummaryDTO>();

  useEffect(() => {
    const controller = new AbortController();
    const current = sessionRef.current.capture();
    setState('loading');
    const load = async () => {
      try {
        const result = await dashboardApi.get(controller.signal);
        if (!current() || controller.signal.aborted) return;
        if (!role || result.role !== role) {
          setData(undefined);
          setOverview(undefined);
          setProjects(new Map());
          setLoadedKey(viewKey);
          setState('denied');
          return;
        }
        const projectIds =
          result.role === 'STUDENT'
            ? [...new Set([...result.dueSoonTasks.map(task => task.projectId), ...result.recentFeedback.map(item => item.projectId)])]
            : [];
        const [summaries, roleOverview] = await Promise.all([
          Promise.all(projectIds.map(id => projectApi.summary(id, controller.signal))),
          result.role === 'STUDENT'
            ? loadStudentOverview(controller.signal).then(value => ({ role: 'STUDENT' as const, data: value }))
            : result.role === 'MENTOR'
              ? loadMentorOverview(controller.signal).then(value => ({ role: 'MENTOR' as const, data: value }))
              : Promise.resolve(undefined),
        ]);
        if (!current() || controller.signal.aborted) return;
        setData(result);
        setOverview(roleOverview);
        setProjects(new Map(summaries.map(summary => [summary.id, summary])));
        setLoadedKey(viewKey);
        setState('ready');
      } catch (error) {
        if (!current() || controller.signal.aborted) return;
        setData(undefined);
        setOverview(undefined);
        setProjects(new Map());
        setLoadedKey(viewKey);
        setState(requestState(error));
      }
    };
    void load();
    return () => controller.abort();
  }, [accountId, role, sessionEpoch, retry, viewKey]);

  const title = role ? titleKeys[role] : 'dashboardStudentTitle';
  return (
    <section className="cf-dashboard" aria-labelledby="cf-dashboard-heading">
      <header className="cf-dashboard-heading">
        <h2 id="cf-dashboard-heading">
          <CfIcon name={role === 'MENTOR' ? 'review' : role === 'ADMIN' || role === 'HEAD' ? 'grid' : 'home'} size={28} />
          {message(locale, title)}
        </h2>
      </header>
      {visibleState !== 'ready' ? (
        <RequestState state={visibleState} retry={() => setRetry(value => value + 1)} />
      ) : (
        visibleData && (
          <DashboardContent data={visibleData} projects={visibleProjects} overview={loadedKey === viewKey ? overview : undefined} />
        )
      )}
    </section>
  );
};
