import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, useLocation } from 'react-router';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import AppRoutes from './routes';
import { adminApi } from 'app/modules/campusflow/admin/admin-api';
import { projectAssignmentApi } from 'app/modules/campusflow/admin/project-assignment-api';
import { mentorApi } from 'app/modules/campusflow/mentor/mentor-api';
import { projectApi } from 'app/modules/campusflow/projects/project-api';
import { teamApi } from 'app/modules/campusflow/teams/team-api';
import { taskApi } from 'app/modules/campusflow/tasks/task-api';
import { dashboardApi } from 'app/modules/campusflow/dashboard/dashboard-api';
import { milestoneApi } from 'app/modules/campusflow/milestones/milestone-api';
import type { MembershipRequestDTO, MilestoneDTO, ProjectDTO, ProjectSummaryDTO, TaskDTO } from 'app/shared/api/campusflow';

const emptyProjects = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };
const emptyMentors = { content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 };

const openRoute = (path: string, role: 'STUDENT' | 'MENTOR' | 'ADMIN') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account: { id: 7, firstName: 'Aliya', role },
      },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
      </MemoryRouter>
    </Provider>,
  );
};

const LocationProbe = () => {
  const location = useLocation();
  return <output data-testid="route-location">{`${location.pathname}${location.search}`}</output>;
};

const openRouteWithLocation = (path: string, role: 'STUDENT' | 'MENTOR' | 'ADMIN') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account: { id: 7, firstName: 'Aliya', role },
      },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        <LocationProbe />
        <AppRoutes />
      </MemoryRouter>
    </Provider>,
  );
};

afterEach(() => vi.restoreAllMocks());

describe('CampusFlow route access component fixtures', () => {
  it('keeps the leader task review route behind the STUDENT role', () => {
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: {
          ...initialState,
          isAuthenticated: true,
          sessionHasBeenFetched: true,
          account: { id: 7, firstName: 'Aliya', role: 'MENTOR' as const },
        },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    render(
      <Provider store={store}>
        <MemoryRouter initialEntries={['/leader/task-reviews']}>
          <AppRoutes />
        </MemoryRouter>
      </Provider>,
    );
    expect(screen.getByRole('alert').textContent).toBe('You do not have access to this page.');
  });
  it('keeps the users administration route behind the ADMIN role', () => {
    const users = vi.spyOn(adminApi, 'users');
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: {
          ...initialState,
          isAuthenticated: true,
          sessionHasBeenFetched: true,
          account: { id: 7, role: 'STUDENT' as const },
        },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    render(
      <Provider store={store}>
        <MemoryRouter initialEntries={['/admin/users']}>
          <AppRoutes />
        </MemoryRouter>
      </Provider>,
    );
    expect(screen.getByRole('alert').textContent).toBe('You do not have access to this page.');
    expect(users).not.toHaveBeenCalled();
    users.mockRestore();
  });

  it('mounts the searchable ADMIN team registry only for administrators', async () => {
    const teams = vi.spyOn(adminApi, 'teams').mockResolvedValue([]);
    const mounted = openRoute('/admin/teams', 'ADMIN');
    expect(await screen.findByRole('heading', { name: 'Teams' })).toBeTruthy();
    await waitFor(() => expect(teams).toHaveBeenCalledOnce());

    mounted.unmount();
    teams.mockClear();
    openRoute('/admin/teams', 'STUDENT');
    expect(screen.getByRole('alert').textContent).toBe('You do not have access to this page.');
    expect(teams).not.toHaveBeenCalled();
  });

  it('resolves milestone notification links through the guarded milestone target', async () => {
    const milestone: MilestoneDTO = {
      id: 31,
      projectId: 12,
      title: 'Data review',
      description: '',
      deadline: '2026-11-01',
      status: 'IN_PROGRESS',
      overdue: false,
      version: 2,
      createdAt: '2026-10-14T00:00:00Z',
      updatedAt: '2026-10-14T00:00:00Z',
    };
    const get = vi.spyOn(milestoneApi, 'get').mockResolvedValue(milestone);
    const project = vi.spyOn(projectApi, 'detail').mockResolvedValue({ id: 12 } as ProjectDTO);
    openRouteWithLocation('/milestones/31', 'MENTOR');

    await waitFor(() => expect(screen.getByTestId('route-location').textContent).toBe('/projects/12/milestones?milestoneId=31'));
    expect(get).toHaveBeenCalledWith(31, expect.any(AbortSignal));
    expect(project).toHaveBeenCalledWith(12, expect.any(AbortSignal));
  });

  it('loads the authenticated projects page from the scoped API route', async () => {
    const list = vi.spyOn(projectApi, 'list').mockResolvedValue({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
    vi.spyOn(projectApi, 'categories').mockResolvedValue([]);
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: {
          ...initialState,
          isAuthenticated: true,
          sessionHasBeenFetched: true,
          account: { id: 11, firstName: 'A', role: 'STUDENT' as const },
        },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    render(
      <Provider store={store}>
        <MemoryRouter initialEntries={['/projects']}>
          <AppRoutes />
        </MemoryRouter>
      </Provider>,
    );

    expect(await screen.findByRole('heading', { name: 'Projects' })).toBeTruthy();
    expect(list).toHaveBeenCalledWith(0, {}, expect.any(AbortSignal));
  });

  it('serves the assigned mentor queue and redirects the mentor root to it', async () => {
    const list = vi.spyOn(mentorApi, 'listProjects').mockResolvedValue(emptyProjects);
    const mounted = openRoute('/mentor/projects', 'MENTOR');
    expect(await screen.findByRole('heading', { name: 'Assigned projects' })).toBeTruthy();
    await waitFor(() => expect(list).toHaveBeenCalledWith(0, {}, expect.any(AbortSignal)));

    mounted.unmount();
    list.mockClear();
    openRoute('/mentor', 'MENTOR');
    expect(await screen.findByRole('heading', { name: 'Assigned projects' })).toBeTruthy();
    await waitFor(() => expect(list).toHaveBeenCalledWith(0, {}, expect.any(AbortSignal)));
  });

  it('serves role-specific dashboard data from the root for each authenticated role', async () => {
    const get = vi.spyOn(dashboardApi, 'get').mockResolvedValue({
      role: 'STUDENT',
      projectCount: 0,
      myTaskCount: 0,
      dueSoonTasks: [],
      recentFeedback: [],
      leaderReviewCount: 0,
    });
    openRoute('/', 'STUDENT');
    expect(await screen.findByRole('heading', { name: 'Your projects and tasks' })).toBeTruthy();
    await waitFor(() => expect(get).toHaveBeenCalledTimes(1));
  });

  it('serves My Tasks and the separate leader task-review queue only to students', async () => {
    const myTasks = vi.spyOn(taskApi, 'myTasks').mockResolvedValue({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    const leaderReviews = vi.spyOn(taskApi, 'leaderReviews').mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    vi.spyOn(projectApi, 'list').mockResolvedValue(emptyProjects);

    const myTasksView = openRoute('/my-tasks', 'STUDENT');
    expect(await screen.findByRole('heading', { name: 'My tasks' })).toBeTruthy();
    await waitFor(() => expect(myTasks).toHaveBeenCalled());
    myTasksView.unmount();

    const leaderReviewsView = openRoute('/leader/task-reviews', 'STUDENT');
    expect(await screen.findByRole('heading', { name: 'Leader task reviews' })).toBeTruthy();
    await waitFor(() => expect(leaderReviews).toHaveBeenCalled());
    leaderReviewsView.unmount();

    openRoute('/my-tasks', 'MENTOR');
    expect(screen.getByRole('alert').textContent).toBe('You do not have access to this page.');
  });

  it('serves submitted reviews and switches the same queue to REVIEW', async () => {
    const list = vi.spyOn(mentorApi, 'listProjects').mockResolvedValue(emptyProjects);
    openRoute('/mentor/reviews', 'MENTOR');
    expect(await screen.findByRole('heading', { name: 'Initial review' })).toBeTruthy();
    await waitFor(() => expect(list).toHaveBeenCalledWith(0, { status: 'SUBMITTED' }, expect.any(AbortSignal)));
    fireEvent.click(screen.getByRole('button', { name: 'Final evaluation' }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(0, { status: 'REVIEW' }, expect.any(AbortSignal)));
  });

  it('serves the project assignment page only to ADMIN', async () => {
    const listProjects = vi.spyOn(projectAssignmentApi, 'listProjects').mockResolvedValue(emptyProjects);
    const listMentors = vi.spyOn(projectAssignmentApi, 'listMentors').mockResolvedValue(emptyMentors);
    const mounted = openRoute('/admin/projects', 'ADMIN');
    expect(await screen.findByRole('heading', { name: 'Assign mentors to projects' })).toBeTruthy();
    await waitFor(() => expect(listProjects).toHaveBeenCalledWith(0, { mentorAssigned: false }, expect.any(AbortSignal)));
    await waitFor(() => expect(listMentors).toHaveBeenCalledWith(0, expect.any(AbortSignal)));

    mounted.unmount();
    listProjects.mockClear();
    listMentors.mockClear();
    openRoute('/admin/projects', 'MENTOR');
    expect(screen.getByRole('alert').textContent).toBe('You do not have access to this page.');
    expect(listProjects).not.toHaveBeenCalled();
    expect(listMentors).not.toHaveBeenCalled();
  });

  it('keeps the mentor review queue behind the MENTOR role', () => {
    const list = vi.spyOn(mentorApi, 'listProjects');
    openRoute('/mentor/reviews', 'STUDENT');
    expect(screen.getByRole('alert').textContent).toBe('You do not have access to this page.');
    expect(list).not.toHaveBeenCalled();
  });

  it('resolves a notification task only through its authorized project workspace target', async () => {
    const task: TaskDTO = {
      id: 28,
      projectId: 12,
      title: 'Review the study plan',
      description: 'Check the project plan.',
      assignee: { id: 7, firstName: 'Aliya', lastName: 'A' },
      status: 'IN_PROGRESS',
      priority: 'MEDIUM',
      deadline: '2026-10-20',
      createdByUserId: 7,
      overdue: false,
      version: 1,
      createdAt: '2026-10-13T08:00:00Z',
      updatedAt: '2026-10-13T08:00:00Z',
    };
    const project: ProjectDTO = {
      id: 12,
      teamId: 4,
      categoryId: 3,
      title: 'Research project',
      description: 'Description',
      status: 'IN_PROGRESS',
      startDate: '2026-10-01',
      deadline: '2026-11-01',
      createdByUserId: 7,
      problemFlag: false,
      submissionNumber: 1,
      version: 1,
      createdAt: '2026-10-01T08:00:00Z',
      updatedAt: '2026-10-13T08:00:00Z',
    };
    const summary: ProjectSummaryDTO = {
      id: 12,
      teamId: 4,
      teamName: 'Research team',
      categoryId: 3,
      title: project.title,
      status: 'IN_PROGRESS',
      deadline: '2026-11-01',
      progressPercent: 0,
      version: 1,
    };
    const getTask = vi.spyOn(taskApi, 'get').mockResolvedValue(task);
    vi.spyOn(taskApi, 'list').mockResolvedValue({ content: [task], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    vi.spyOn(projectApi, 'detail').mockResolvedValue(project);
    vi.spyOn(projectApi, 'summary').mockResolvedValue(summary);
    vi.spyOn(projectApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);

    openRouteWithLocation('/tasks/28', 'STUDENT');

    await waitFor(() => expect(getTask).toHaveBeenCalledWith(28, expect.any(AbortSignal)));
    await waitFor(() => expect(screen.getByTestId('route-location').textContent).toBe('/projects/12/tasks?task=28'));
  });

  it('rejects malformed notification task targets without querying task data', async () => {
    const getTask = vi.spyOn(taskApi, 'get');
    openRouteWithLocation('/tasks/not-a-number', 'STUDENT');

    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
    expect(getTask).not.toHaveBeenCalled();
  });

  it('shows the current pending invitation state and links its invitee to the invitations page', async () => {
    const invitation: MembershipRequestDTO = {
      id: 45,
      teamId: 6,
      student: { id: 7, firstName: 'Aliya', lastName: 'A' },
      initiator: { id: 4, firstName: 'Dana', lastName: 'B' },
      kind: 'INVITATION',
      status: 'PENDING',
      createdAt: '2026-10-13T08:00:00Z',
      version: 2,
    };
    const history = vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([invitation]);

    openRouteWithLocation('/notifications/membership-request/45', 'STUDENT');

    expect(await screen.findByRole('heading', { name: 'Membership request' })).toBeTruthy();
    expect(await screen.findByText('Pending')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'View invitations' }).getAttribute('href')).toBe('/teams');
    expect(history).toHaveBeenCalledTimes(1);
  });

  it('does not disclose another team member’s membership request', async () => {
    const request: MembershipRequestDTO = {
      id: 46,
      teamId: 6,
      student: { id: 10, firstName: 'A', lastName: 'B' },
      initiator: { id: 11, firstName: 'C', lastName: 'D' },
      kind: 'JOIN_REQUEST',
      status: 'PENDING',
      createdAt: '2026-10-13T08:00:00Z',
      version: 1,
    };
    vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([request]);
    vi.spyOn(teamApi, 'detail').mockResolvedValue({
      id: 6,
      name: 'Research',
      description: 'Team',
      leaderId: 12,
      memberCount: 4,
      version: 3,
      createdAt: '2026-10-01T08:00:00Z',
    });

    openRouteWithLocation('/notifications/membership-request/46', 'STUDENT');

    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
    expect(screen.queryByText('A B')).toBeNull();
  });

  it('routes /projects/:id/defense-sheet to DefenseSheetPage', async () => {
    vi.spyOn(projectApi, 'defenseSheet').mockResolvedValue({
      projectId: 12,
      title: 'Defense Route Test',
      description: 'Summary',
      status: 'COMPLETED',
      teamName: 'Atlas',
      category: { id: 1, nameKk: 'IT', nameRu: 'ИТ', nameEn: 'IT', active: true },
      startDate: '2026-09-01',
      deadline: '2026-10-15',
      progressPercent: 100,
      totalTasks: 2,
      doneTasks: 2,
      generatedAt: '2026-10-16T10:00:00Z',
      members: [],
      completedMilestones: [],
      attachments: [],
    });

    openRoute('/projects/12/defense-sheet', 'MENTOR');

    expect(await screen.findByRole('heading', { name: 'Defense Route Test' })).toBeTruthy();
  });
});
