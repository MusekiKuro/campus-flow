import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { act, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type {
  AccountDTO,
  AdminDashboardDTO,
  MentorDashboardDTO,
  MentorFeedbackDTO,
  PageProjectSummaryDTO,
  PageTaskDTO,
  ProjectDTO,
  ProjectSummaryDTO,
  StudentDashboardDTO,
  TaskDTO,
} from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale from 'app/shared/reducers/locale';
import { projectApi } from '../projects/project-api';
import { mentorApi } from '../mentor/mentor-api';
import { taskApi } from '../tasks/task-api';
import { dashboardApi } from './dashboard-api';
import { DashboardPage } from './dashboard';

const account: AccountDTO = {
  id: 7,
  firstName: 'Aliya',
  lastName: 'Student',
  email: 'aliya@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const makeTask = (overrides: Partial<TaskDTO> = {}): TaskDTO => ({
  id: 38,
  projectId: 12,
  title: 'Prepare field notes',
  description: 'Record observations',
  assignee: { id: account.id, firstName: account.firstName, lastName: account.lastName },
  status: 'IN_PROGRESS',
  priority: 'HIGH',
  deadline: '2026-10-20',
  createdByUserId: account.id,
  overdue: false,
  version: 1,
  createdAt: '2026-10-13T08:00:00Z',
  updatedAt: '2026-10-13T08:00:00Z',
  ...overrides,
});
const project: ProjectSummaryDTO = {
  id: 12,
  teamId: 5,
  teamName: 'Field team',
  categoryId: 3,
  title: 'Water study',
  status: 'IN_PROGRESS',
  deadline: '2026-11-01',
  progressPercent: 25,
  version: 2,
};
const feedback: MentorFeedbackDTO = {
  id: 21,
  projectId: 12,
  mentor: { id: 4, firstName: 'Dana', lastName: 'Mentor' },
  text: 'Add the observation dates to the notes.',
  createdAt: '2026-10-14T08:00:00Z',
};
const projectPage = (
  content: ProjectSummaryDTO[],
  page = 0,
  totalElements = content.length,
  totalPages = content.length ? 1 : 0,
): PageProjectSummaryDTO => ({
  content,
  page,
  size: 20,
  totalElements,
  totalPages,
});
const taskPage = (content: TaskDTO[] = [], totalElements = content.length, size = 20): PageTaskDTO => ({
  content,
  page: 0,
  size,
  totalElements,
  totalPages: totalElements ? Math.ceil(totalElements / size) : 0,
});
const projectDetail = (id: number, problemFlag = false): ProjectDTO => ({
  id,
  teamId: project.teamId,
  categoryId: project.categoryId,
  mentorId: 4,
  title: project.title,
  description: 'Water quality research project.',
  status: 'IN_PROGRESS',
  startDate: '2026-09-01',
  deadline: project.deadline,
  createdByUserId: 7,
  problemFlag,
  submissionNumber: 1,
  version: 1,
  createdAt: '2026-09-01T08:00:00Z',
  updatedAt: '2026-10-13T08:00:00Z',
});
const renderDashboard = (role: 'STUDENT' | 'MENTOR' | 'ADMIN' = 'STUDENT') => {
  const currentAccount = { ...account, role };
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account: currentAccount,
      },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  const view = render(
    <Provider store={store}>
      <MemoryRouter>
        <DashboardPage />
      </MemoryRouter>
    </Provider>,
  );
  return { ...view, store, currentAccount };
};
const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};

beforeEach(() => {
  vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));
  vi.spyOn(projectApi, 'detail').mockResolvedValue(projectDetail(project.id, true));
  vi.spyOn(mentorApi, 'listProjects').mockResolvedValue(projectPage([project]));
  vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue({
    totalProjects: 1,
    activeProjects: 1,
    atRiskProjects: 1,
    overdueProjects: 0,
    inactiveTeams: 0,
    reviewBottlenecks: 0,
    problemProjects: 1,
    projects: [
      {
        projectId: project.id,
        title: project.title,
        teamId: project.teamId,
        teamName: project.teamName,
        status: project.status,
        deadline: project.deadline,
        progressPercent: project.progressPercent,
        riskReasons: ['PROBLEM_FLAG'],
        overdueTaskCount: 0,
        uncheckedMilestoneCount: 0,
        problemFlag: true,
      },
    ],
  });
  vi.spyOn(taskApi, 'myTasks').mockResolvedValue(taskPage());
});

afterEach(() => vi.restoreAllMocks());

describe('role dashboards', () => {
  it('shows the student server totals, upcoming task context, recent feedback, and separate leader queue', async () => {
    const payload: StudentDashboardDTO = {
      role: 'STUDENT',
      projectCount: 4,
      myTaskCount: 23,
      dueSoonTasks: [makeTask()],
      recentFeedback: [feedback],
      leaderReviewCount: 2,
    };
    const load = vi.spyOn(dashboardApi, 'get').mockResolvedValue(payload);
    const projectSummary = vi.spyOn(projectApi, 'summary').mockResolvedValue(project);

    renderDashboard();

    expect(await screen.findByRole('heading', { name: 'Your projects and tasks' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Available projects 4' }).getAttribute('href')).toBe('/projects');
    expect(screen.getByRole('link', { name: 'My assigned tasks 23' }).getAttribute('href')).toBe('/my-tasks');
    expect(screen.getByRole('link', { name: 'Tasks waiting for leader review 2' }).getAttribute('href')).toBe('/leader/task-reviews');
    expect(screen.getByText('Water study · Field team')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Prepare field notes' }).getAttribute('href')).toBe('/projects/12/tasks?task=38');
    expect(screen.getByText('Add the observation dates to the notes.')).toBeTruthy();
    expect(load).toHaveBeenCalledTimes(1);
    expect(projectSummary).toHaveBeenCalledWith(12, expect.any(AbortSignal));
  });

  it('renders bounded accessible student projects, filterable embedded tasks, and server task totals', async () => {
    const projects = Array.from({ length: 7 }, (_, index) => ({ ...project, id: 30 + index, title: `Student project ${index + 1}` }));
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage(projects, 0, 7, 1));
    const requests: { filters: Record<string, unknown>; size: number }[] = [];
    vi.spyOn(taskApi, 'myTasks').mockImplementation((_page, filters, size = 20) => {
      requests.push({ filters, size });
      return Promise.resolve(
        taskPage(
          [],
          filters.status === 'DONE'
            ? 15
            : filters.status === 'TODO'
              ? 2
              : filters.status === 'IN_PROGRESS'
                ? 3
                : filters.status === 'REVIEW'
                  ? 4
                  : 0,
          size,
        ),
      );
    });
    vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'STUDENT',
      projectCount: 7,
      myTaskCount: 45,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 0,
    });

    renderDashboard();

    expect(await screen.findByRole('heading', { name: 'My projects' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Student project 1' }).getAttribute('href')).toBe('/projects/30/overview');
    expect(screen.getByRole('link', { name: 'Student project 5' })).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'Student project 6' })).toBeNull();
    expect(screen.getByRole('link', { name: 'View all projects' }).getAttribute('href')).toBe('/projects');
    expect(screen.getByRole('link', { name: 'Completed tasks 15' }).getAttribute('href')).toBe('/my-tasks?status=DONE');
    expect(screen.getByText('9')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'My tasks' })).toBeTruthy();
    expect(screen.getByLabelText('Status')).toBeTruthy();
    await waitFor(() => expect(requests.some(request => Object.keys(request.filters).length === 0 && request.size === 10)).toBe(true));
    expect(document.querySelectorAll('#cf-dashboard-my-tasks-heading')).toHaveLength(1);
    expect(document.querySelectorAll('#cf-my-tasks-heading')).toHaveLength(0);
    expect(requests).toContainEqual({ filters: { status: 'DONE' }, size: 1 });
    expect(requests.filter(request => request.filters.status !== undefined && request.filters.status !== 'DONE')).toHaveLength(3);
  });

  it('shows mentor workflow counts from the mentor projection, keeping the two review queues distinct', async () => {
    const payload: MentorDashboardDTO = {
      role: 'MENTOR',
      assignedCount: 8,
      activeCount: 3,
      submittedCount: 2,
      reviewCount: 1,
      completedCount: 4,
      problemCount: 1,
      overdueCount: 2,
    };
    vi.spyOn(dashboardApi, 'get').mockResolvedValue(payload);

    renderDashboard('MENTOR');

    expect(await screen.findByRole('heading', { name: 'Assigned project overview' })).toBeTruthy();
    expect(screen.getByText('3')).toBeTruthy();
    expect(screen.getAllByText('Submitted for review').length).toBeGreaterThan(1);
    expect(screen.getAllByText('Final review').length).toBeGreaterThan(1);
    expect(screen.getByRole('link', { name: /Submitted for review/ }).getAttribute('href')).toBe('/mentor/reviews');
    expect(screen.getByRole('link', { name: /Final review/ }).getAttribute('href')).toBe('/mentor/reviews');
    expect(screen.queryByText('Your projects and tasks')).toBeNull();
  });

  it('renders real mentor submitted/final review rows and opens scoped project workflows', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue({
      totalProjects: 2,
      activeProjects: 0,
      atRiskProjects: 0,
      overdueProjects: 0,
      inactiveTeams: 0,
      reviewBottlenecks: 0,
      problemProjects: 0,
      projects: [
        {
          projectId: 41,
          title: 'Submitted proposal',
          teamId: 5,
          teamName: 'Field team',
          status: 'SUBMITTED',
          deadline: '2026-11-01',
          progressPercent: 10,
          riskReasons: [],
          overdueTaskCount: 0,
          uncheckedMilestoneCount: 0,
          problemFlag: false,
        },
        {
          projectId: 42,
          title: 'Final review project',
          teamId: 5,
          teamName: 'Field team',
          status: 'REVIEW',
          deadline: '2026-11-01',
          progressPercent: 95,
          riskReasons: [],
          overdueTaskCount: 0,
          uncheckedMilestoneCount: 0,
          problemFlag: false,
        },
      ],
    });
    vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'MENTOR',
      assignedCount: 2,
      activeCount: 0,
      submittedCount: 1,
      reviewCount: 1,
      completedCount: 0,
      problemCount: 0,
      overdueCount: 0,
    });

    renderDashboard('MENTOR');

    await waitFor(() => expect(screen.getAllByRole('link', { name: 'Submitted proposal' }).length).toBeGreaterThan(0));
    expect(screen.getAllByRole('link', { name: 'Submitted proposal' })[0].getAttribute('href')).toBe('/projects/41/overview');
    expect(screen.getAllByRole('link', { name: 'Final review project' })[0].getAttribute('href')).toBe('/projects/42/evaluation');
    expect(screen.getAllByRole('link', { name: 'Open review queue' })).toHaveLength(2);
    expect(screen.getByRole('heading', { name: 'Projects with upcoming deadlines or a problem flag' })).toBeTruthy();
    expect(mentorApi.analyticsOverview).toHaveBeenCalledWith(expect.any(AbortSignal));
  });

  it('keeps mentor project attention unavailable after an analytics read failure instead of showing an empty state', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview').mockRejectedValue(new Error('analytics unavailable'));
    vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'MENTOR',
      assignedCount: 1,
      activeCount: 1,
      submittedCount: 0,
      reviewCount: 0,
      completedCount: 0,
      problemCount: 1,
      overdueCount: 0,
    });

    renderDashboard('MENTOR');

    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.queryByText('No projects need attention.')).toBeNull();
  });

  it.each([403, 404])('does not render fabricated student totals when personal task count query returns %s', async status => {
    vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'STUDENT',
      projectCount: 4,
      myTaskCount: 18,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 0,
    });
    vi.spyOn(taskApi, 'myTasks').mockRejectedValue({ isAxiosError: true, response: { status } });

    renderDashboard();

    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
    expect(screen.queryByText('Completed tasks')).toBeNull();
    expect(screen.queryByText('Overdue tasks')).toBeNull();
  });

  it('shows administrator totals with role precedence from the server response', async () => {
    const payload: AdminDashboardDTO = {
      role: 'ADMIN',
      userCounts: { STUDENT: 32, MENTOR: 4, ADMIN: 2 },
      blockedUserCount: 3,
      projectCounts: {
        DRAFT: 2,
        SUBMITTED: 1,
        APPROVED: 1,
        REJECTED: 1,
        IN_PROGRESS: 6,
        REVIEW: 2,
        COMPLETED: 7,
      },
      unassignedSubmissionCount: 1,
    };
    vi.spyOn(dashboardApi, 'get').mockResolvedValue(payload);

    renderDashboard('ADMIN');

    expect(await screen.findByRole('heading', { name: 'Administration overview' })).toBeTruthy();
    expect(screen.getByText('32')).toBeTruthy();
    expect(screen.getByText('3')).toBeTruthy();
    expect(screen.getByText('Submissions without an assigned mentor')).toBeTruthy();
    expect(screen.queryByText('Assigned project overview')).toBeNull();
  });

  it('does not render a student payload for an account whose current role is mentor', async () => {
    vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'STUDENT',
      projectCount: 4,
      myTaskCount: 23,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 0,
    });

    renderDashboard('MENTOR');

    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
    expect(screen.queryByText('23')).toBeNull();
  });

  it.each([403, 404])('shows a denied state for dashboard access response %s', async status => {
    vi.spyOn(dashboardApi, 'get').mockRejectedValue({ isAxiosError: true, response: { status } });

    renderDashboard();

    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
  });

  it('keeps the loading state and ignores dashboard data returned for the previous account', async () => {
    const first = deferred<ReturnType<typeof dashboardApi.get> extends Promise<infer T> ? T : never>();
    const next: StudentDashboardDTO = {
      role: 'STUDENT',
      projectCount: 1,
      myTaskCount: 0,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 0,
    };
    let callCount = 0;
    vi.spyOn(dashboardApi, 'get').mockImplementation(() => {
      callCount += 1;
      return callCount === 1 ? first.promise : Promise.resolve(next);
    });
    const view = renderDashboard();
    expect(screen.getByRole('status').textContent).toContain('Loading');
    await waitFor(() => expect(dashboardApi.get).toHaveBeenCalledTimes(1));

    act(() =>
      view.store.dispatch(
        accountUpdated({ account: { ...view.currentAccount, id: 13, firstName: 'Bota' }, sessionEpoch: getAuthSessionEpoch() }),
      ),
    );
    expect(await screen.findByRole('heading', { name: 'Your projects and tasks' })).toBeTruthy();
    first.resolve({
      role: 'STUDENT',
      projectCount: 99,
      myTaskCount: 99,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 99,
    });

    await waitFor(() => expect(screen.queryByText('99')).toBeNull());
    expect(screen.getByRole('link', { name: 'Available projects 1' }).getAttribute('href')).toBe('/projects');
  });

  it('ignores overview rows still pending from a previous login generation of the same account', async () => {
    const staleProjects = deferred<PageProjectSummaryDTO>();
    const currentProject = { ...project, id: 88, title: 'Current session project' };
    const staleProject = { ...project, id: 89, title: 'Stale session project' };
    let projectListCalls = 0;
    vi.spyOn(projectApi, 'list').mockImplementation(() => {
      projectListCalls += 1;
      return projectListCalls === 1 ? staleProjects.promise : Promise.resolve(projectPage([currentProject]));
    });
    vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'STUDENT',
      projectCount: 1,
      myTaskCount: 0,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 0,
    });
    const view = renderDashboard();
    await waitFor(() => expect(projectApi.list).toHaveBeenCalledTimes(1));

    act(() => {
      advanceAuthSessionEpoch();
      view.store.dispatch(accountUpdated({ account: { ...view.currentAccount }, sessionEpoch: getAuthSessionEpoch() }));
    });
    expect(await screen.findByRole('link', { name: 'Current session project' })).toBeTruthy();
    await waitFor(() => expect(projectApi.list).toHaveBeenCalledTimes(3));
    staleProjects.resolve(projectPage([staleProject]));

    await waitFor(() => expect(screen.queryByRole('link', { name: 'Stale session project' })).toBeNull());
    expect(screen.getByRole('link', { name: 'Current session project' })).toBeTruthy();
  });
});
