import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AccountDTO, PageProjectSummaryDTO, PageTaskDTO, ProjectSummaryDTO, TaskDTO } from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale from 'app/shared/reducers/locale';
import { projectApi } from '../projects/project-api';
import { MyTasks, LeaderTaskReviews } from './my-tasks';
import { taskApi } from './task-api';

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
const task = (id = 38, overrides: Partial<TaskDTO> = {}): TaskDTO => ({
  id,
  projectId: project.id,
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
const taskPage = (content: TaskDTO[], totalElements = content.length, page = 0, size = 20): PageTaskDTO => ({
  content,
  page,
  size,
  totalElements,
  totalPages: Math.ceil(totalElements / size),
});
const projectPage = (content: ProjectSummaryDTO[]): PageProjectSummaryDTO => ({
  content,
  page: 0,
  size: 20,
  totalElements: content.length,
  totalPages: content.length ? 1 : 0,
});
const setup = (component: React.ReactElement = <MyTasks />, initialEntry = '/') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  const view = render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[initialEntry]}>{component}</MemoryRouter>
    </Provider>,
  );
  return { ...view, store };
};
const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};

afterEach(() => vi.restoreAllMocks());

describe('My Tasks', () => {
  it('uses the server total and real project metadata, then links into the existing task workflow', async () => {
    const list = vi.spyOn(taskApi, 'myTasks').mockResolvedValue(taskPage([task()], 57));
    const visibleProjects = vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));

    setup();

    expect(await screen.findByRole('heading', { name: 'My tasks' })).toBeTruthy();
    expect(await screen.findByText('Tasks: 57')).toBeTruthy();
    expect(screen.getByText('Water study · Field team')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Prepare field notes' }).getAttribute('href')).toBe('/projects/12/tasks?task=38');
    expect(list).toHaveBeenCalledWith(0, {}, 20, 'deadline,asc', expect.any(AbortSignal));
    expect(visibleProjects).toHaveBeenCalledWith(0, {}, expect.any(AbortSignal));
  });

  it('restores a requested status filter from the dashboard metric link', async () => {
    const list = vi.spyOn(taskApi, 'myTasks').mockResolvedValue(taskPage([task(89, { status: 'DONE' })], 8));
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));

    setup(<MyTasks />, '/my-tasks?status=DONE');

    expect(await screen.findByRole('link', { name: 'Prepare field notes' })).toBeTruthy();
    expect((screen.getByLabelText('Status') as HTMLSelectElement).value).toBe('DONE');
    expect(list).toHaveBeenCalledWith(0, { status: 'DONE' }, 20, 'deadline,asc', expect.any(AbortSignal));
  });

  it('applies team, project, status, priority, and date filters without losing them on conflict', async () => {
    const list = vi
      .spyOn(taskApi, 'myTasks')
      .mockResolvedValueOnce(taskPage([task()], 101))
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } });
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));
    setup();

    await screen.findByRole('heading', { name: 'My tasks' });
    fireEvent.change(screen.getByLabelText('Team'), { target: { value: '5' } });
    fireEvent.change(screen.getByLabelText('Project'), { target: { value: '12' } });
    fireEvent.change(screen.getByLabelText('Status'), { target: { value: 'IN_PROGRESS' } });
    fireEvent.change(screen.getByLabelText('Priority'), { target: { value: 'HIGH' } });
    fireEvent.change(screen.getByLabelText('Deadline from'), { target: { value: '2026-10-14' } });
    fireEvent.change(screen.getByLabelText('Deadline to'), { target: { value: '2026-10-30' } });
    fireEvent.click(screen.getByRole('button', { name: 'Apply filters' }));

    await screen.findByRole('alert');
    expect(list).toHaveBeenLastCalledWith(
      0,
      {
        teamId: 5,
        projectId: 12,
        status: 'IN_PROGRESS',
        priority: 'HIGH',
        deadlineFrom: '2026-10-14',
        deadlineTo: '2026-10-30',
      },
      20,
      'deadline,asc',
      expect.any(AbortSignal),
    );
    expect((screen.getByLabelText('Team') as HTMLSelectElement).value).toBe('5');
    expect((screen.getByLabelText('Project') as HTMLSelectElement).value).toBe('12');
    expect((screen.getByLabelText('Deadline from') as HTMLInputElement).value).toBe('2026-10-14');
  });

  it('requests the selected page size and follows the server page count', async () => {
    const list = vi
      .spyOn(taskApi, 'myTasks')
      .mockResolvedValueOnce(taskPage([task()], 101))
      .mockResolvedValueOnce(taskPage([task(90)], 101, 0, 50))
      .mockResolvedValueOnce(taskPage([task(99)], 101, 1, 50));
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));
    setup();

    await screen.findByRole('heading', { name: 'My tasks' });
    fireEvent.change(screen.getByLabelText('Tasks per page'), { target: { value: '50' } });
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(0, {}, 50, 'deadline,asc', expect.any(AbortSignal)));
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(1, {}, 50, 'deadline,asc', expect.any(AbortSignal)));
  });

  it('clamps a stale My Tasks page to the last page that still exists', async () => {
    const list = vi
      .spyOn(taskApi, 'myTasks')
      .mockResolvedValueOnce(taskPage([task(80, { title: 'Earlier task' })], 25, 0, 20))
      .mockResolvedValueOnce(taskPage([], 5, 1, 20))
      .mockResolvedValueOnce(taskPage([task(81, { title: 'Remaining task' })], 5, 0, 20));
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));
    setup();

    expect(await screen.findByRole('link', { name: 'Earlier task' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(1, {}, 20, 'deadline,asc', expect.any(AbortSignal)));

    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    expect(list).toHaveBeenLastCalledWith(0, {}, 20, 'deadline,asc', expect.any(AbortSignal));
    expect(await screen.findByRole('link', { name: 'Remaining task' })).toBeTruthy();
    expect(screen.queryByText('No tasks are assigned to you.')).toBeNull();
  });

  it.each([403, 404])('shows a denied state for My Tasks access response %s', async status => {
    vi.spyOn(taskApi, 'myTasks').mockRejectedValue({ isAxiosError: true, response: { status } });
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));

    setup();

    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
  });

  it('shows loading and empty separately when the current user has no assigned tasks', async () => {
    const request = deferred<PageTaskDTO>();
    vi.spyOn(taskApi, 'myTasks').mockReturnValue(request.promise);
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([]));

    setup();
    expect(screen.getByRole('status').textContent).toContain('Loading');
    request.resolve(taskPage([], 0));

    expect(await screen.findByText('No tasks are assigned to you.')).toBeTruthy();
    expect(screen.getByRole('alert').textContent).toContain('No tasks are assigned to you.');
  });

  it('clears cached filter choices when a renewed session is denied', async () => {
    const list = vi
      .spyOn(taskApi, 'myTasks')
      .mockResolvedValueOnce(taskPage([task()]))
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 403 } });
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));
    const view = setup();

    await screen.findByRole('link', { name: 'Prepare field notes' });
    expect(screen.getByLabelText('Team').textContent).toContain('Field team');

    act(() => {
      advanceAuthSessionEpoch();
      view.store.dispatch(accountUpdated({ account: { ...account }, sessionEpoch: getAuthSessionEpoch() }));
    });

    expect(await screen.findByRole('alert')).toBeTruthy();
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
    expect(screen.getByLabelText('Team').textContent).not.toContain('Field team');
  });

  it('ignores task results from the previous account after an account change', async () => {
    const previous = deferred<PageTaskDTO>();
    let calls = 0;
    vi.spyOn(taskApi, 'myTasks').mockImplementation(() => {
      calls += 1;
      return calls === 1 ? previous.promise : Promise.resolve(taskPage([task(91, { title: 'Current account task' })]));
    });
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));
    const view = setup();
    await waitFor(() => expect(taskApi.myTasks).toHaveBeenCalledTimes(1));

    act(() =>
      view.store.dispatch(accountUpdated({ account: { ...account, id: 13, firstName: 'Bota' }, sessionEpoch: getAuthSessionEpoch() })),
    );
    expect(await screen.findByRole('link', { name: 'Current account task' })).toBeTruthy();
    previous.resolve(taskPage([task(92, { title: 'Previous account secret' })]));

    await waitFor(() => expect(screen.queryByText('Previous account secret')).toBeNull());
    expect(screen.getByRole('link', { name: 'Current account task' })).toBeTruthy();
  });
});

describe('leader task review queue', () => {
  it('clamps a stale leader queue page instead of showing a false empty state', async () => {
    const list = vi
      .spyOn(taskApi, 'leaderReviews')
      .mockResolvedValueOnce(taskPage([task(82, { title: 'Earlier review' })], 25, 0, 20))
      .mockResolvedValueOnce(taskPage([], 5, 1, 20))
      .mockResolvedValueOnce(taskPage([task(83, { title: 'Remaining review', status: 'REVIEW' })], 5, 0, 20));
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));

    setup(<LeaderTaskReviews />);

    expect(await screen.findByRole('link', { name: 'Earlier review' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith(1, 20, 'deadline,asc', expect.any(AbortSignal)));

    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    expect(list).toHaveBeenLastCalledWith(0, 20, 'deadline,asc', expect.any(AbortSignal));
    expect(await screen.findByRole('link', { name: 'Remaining review' })).toBeTruthy();
    expect(screen.queryByText('No tasks are waiting for leader review.')).toBeNull();
  });

  it('loads the separate leader queue and keeps tasks open in the existing review flow', async () => {
    const list = vi.spyOn(taskApi, 'leaderReviews').mockResolvedValue(taskPage([task(42, { status: 'REVIEW' })], 1));
    const myTasks = vi.spyOn(taskApi, 'myTasks');
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage([project]));

    setup(<LeaderTaskReviews />);

    expect(await screen.findByRole('heading', { name: 'Leader task reviews' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Prepare field notes' }).getAttribute('href')).toBe('/projects/12/tasks?task=42');
    expect(list).toHaveBeenCalledWith(0, 20, 'deadline,asc', expect.any(AbortSignal));
    expect(myTasks).not.toHaveBeenCalled();
  });
});
