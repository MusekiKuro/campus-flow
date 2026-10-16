import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, useSearchParams } from 'react-router';
import type { AccountDTO, PageTaskDTO, ProjectDTO, TaskDTO, TaskHistoryDTO, TaskStatus, UserSummaryDTO } from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { TaskBoard } from './task-board';
import { taskApi } from './task-api';
import { taskText } from './task-copy';
import { canDeleteTask, canEditTaskFields, taskActionsFor } from './task-policy';
import { attachmentApi } from '../attachments/attachment-api';

const leader: AccountDTO = {
  id: 11,
  firstName: 'Aida',
  lastName: 'Leader',
  email: 'aida@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const member: UserSummaryDTO = { id: 12, firstName: 'Bota', lastName: 'Member' };
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Field study',
  description: 'Research tasks',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-10-30',
  createdByUserId: leader.id,
  problemFlag: false,
  submissionNumber: 0,
  version: 2,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const makeTask = (id: number, status: TaskStatus, overrides: Partial<TaskDTO> = {}): TaskDTO => ({
  id,
  projectId: project.id,
  title: `Task ${id}`,
  description: 'Task description',
  assignee: member,
  status,
  priority: 'MEDIUM',
  deadline: '2026-10-22',
  createdByUserId: leader.id,
  overdue: false,
  version: 1,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
  ...overrides,
});
const page = (content: TaskDTO[], totalElements = content.length, currentPage = 0): PageTaskDTO => ({
  content,
  page: currentPage,
  size: 20,
  totalElements,
  totalPages: Math.ceil(totalElements / 20),
});
const history: TaskHistoryDTO[] = [
  {
    id: 1,
    taskId: 21,
    eventType: 'CREATED',
    actor: { id: leader.id, firstName: leader.firstName, lastName: leader.lastName },
    newStatus: 'TODO',
    occurredAt: '2026-10-12T08:00:00Z',
  },
];

const QueryProbe = () => {
  const [searchParams, setSearchParams] = useSearchParams();
  return (
    <>
      <output data-testid="search-params">{searchParams.toString()}</output>
      <button type="button" onClick={() => setSearchParams(new URLSearchParams('task=202&keep=changed'))}>
        Change task query
      </button>
    </>
  );
};

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};

const setup = (
  canWrite = true,
  isLeader = true,
  canWriteAttachments = false,
  account: AccountDTO = leader,
  currentProject: ProjectDTO = project,
  initialPath = '/projects/7/tasks',
  selectedLocale: 'en' | 'ru' | 'kk' = 'en',
) => {
  draftState.activate(account.id);
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: selectedLocale, loadedKeys: [selectedLocale], lastChange: 0 },
    },
  });
  const renderBoard = (projectValue: ProjectDTO) => (
    <Provider store={store}>
      <MemoryRouter initialEntries={[initialPath]}>
        <QueryProbe />
        <TaskBoard
          project={projectValue}
          canWrite={canWrite}
          canWriteAttachments={canWriteAttachments}
          isLeader={isLeader}
          participants={[{ id: leader.id, firstName: leader.firstName, lastName: leader.lastName }, member]}
          onChanged={vi.fn()}
        />
      </MemoryRouter>
    </Provider>
  );
  const view = render(renderBoard(currentProject));
  return { ...view, store, renderProject: (nextProject: ProjectDTO) => view.rerender(renderBoard(nextProject)) };
};

beforeEach(() => {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query.includes('max-width') ? true : false,
    media: query,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  vi.spyOn(taskApi, 'list').mockResolvedValue(page([]));
  vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(21, 'TODO'));
  vi.spyOn(taskApi, 'history').mockResolvedValue(history);
  vi.spyOn(taskApi, 'create').mockResolvedValue(makeTask(22, 'TODO'));
  vi.spyOn(taskApi, 'update').mockResolvedValue(makeTask(21, 'TODO'));
  vi.spyOn(taskApi, 'assign').mockResolvedValue(makeTask(21, 'TODO'));
  vi.spyOn(taskApi, 'remove').mockResolvedValue();
  vi.spyOn(taskApi, 'action').mockResolvedValue(makeTask(21, 'IN_PROGRESS'));
  vi.spyOn(attachmentApi, 'list').mockResolvedValue([]);
  vi.spyOn(attachmentApi, 'upload').mockResolvedValue({
    id: 41,
    projectId: project.id,
    taskId: 21,
    fileName: 'Task notes.pdf',
    mediaType: 'application/pdf',
    sizeBytes: 12,
    uploadedBy: { id: leader.id, firstName: leader.firstName, lastName: leader.lastName },
    uploadedAt: '2026-10-13T08:00:00Z',
    version: 1,
  });
  vi.spyOn(attachmentApi, 'download').mockResolvedValue({ blob: new Blob(['test']), filename: 'Task notes.pdf' });
  vi.spyOn(attachmentApi, 'remove').mockResolvedValue(undefined);
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  draftState.clear();
});

describe('project task board', () => {
  it('formats task-board deadlines as numeric Kazakh dates', async () => {
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'TODO', { deadline: '2026-10-22' })]));
    setup(true, true, false, leader, project, '/projects/7/tasks', 'kk');

    expect(await screen.findByText('22.10.2026')).toBeTruthy();
  });

  it('formats task-detail deadlines and history timestamps as numeric Kazakh dates', async () => {
    vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(21, 'TODO', { deadline: '2026-10-22' }));
    vi.spyOn(taskApi, 'history').mockResolvedValue([{ ...history[0], occurredAt: '2026-10-12T08:00:00Z' }]);
    setup(true, true, false, leader, project, '/projects/7/tasks?task=21', 'kk');

    expect(await screen.findByText('22.10.2026')).toBeTruthy();
    expect(await screen.findByText(/^12\.10\.2026/)).toBeTruthy();
  });

  it('applies the project, role, assignee, and task-status gates from the server workflow', () => {
    const todo = makeTask(21, 'TODO');
    const inProgress = makeTask(22, 'IN_PROGRESS');
    const review = makeTask(23, 'REVIEW');
    const done = makeTask(24, 'DONE');

    expect(canEditTaskFields(project, todo, true)).toBe(true);
    expect(canEditTaskFields(project, review, true)).toBe(false);
    expect(canEditTaskFields({ ...project, status: 'REVIEW' }, todo, true)).toBe(false);
    expect(canEditTaskFields(project, todo, false)).toBe(false);
    expect(canDeleteTask(project, todo, true, false, leader.id)).toBe(true);
    expect(canDeleteTask(project, inProgress, true, false, leader.id)).toBe(false);
    expect(canDeleteTask(project, inProgress, true, true, leader.id)).toBe(true);
    expect(taskActionsFor(project, inProgress, member.id, false)).toEqual(['submit-review']);
    expect(taskActionsFor(project, review, leader.id, true)).toEqual(['approve', 'return']);
    expect(taskActionsFor(project, done, leader.id, true)).toEqual(['reopen']);
    expect(taskActionsFor({ ...project, status: 'APPROVED' }, todo, leader.id, true)).toEqual([]);
  });

  it('uses server totals for each board lane and preserves the same priority and assignee filters', async () => {
    const statuses: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'REVIEW', 'DONE'];
    vi.spyOn(taskApi, 'list').mockImplementation((_projectId, _page, filters) => {
      const status = filters.status as TaskStatus;
      return Promise.resolve(page([makeTask(statuses.indexOf(status) + 1, status)], status === 'TODO' ? 25 : 1));
    });
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query.includes('max-width') ? false : false,
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }));
    setup();
    const todoHeading = await screen.findByRole('heading', { name: 'To do' });
    expect(todoHeading.parentElement?.querySelector('strong')?.textContent).toBe('25');
    expect(taskApi.list).toHaveBeenCalledWith(project.id, 0, { status: 'REVIEW' }, expect.any(AbortSignal), 'deadline,asc');

    fireEvent.change(screen.getByLabelText('Priority'), { target: { value: 'HIGH' } });
    await waitFor(() =>
      expect(taskApi.list).toHaveBeenCalledWith(
        project.id,
        0,
        expect.objectContaining({ priority: 'HIGH', status: 'DONE' }),
        expect.any(AbortSignal),
        'deadline,asc',
      ),
    );

    fireEvent.change(screen.getByLabelText('Assignee'), { target: { value: String(member.id) } });
    await waitFor(() =>
      expect(taskApi.list).toHaveBeenCalledWith(
        project.id,
        0,
        expect.objectContaining({ priority: 'HIGH', assigneeId: member.id, status: 'IN_PROGRESS' }),
        expect.any(AbortSignal),
        'deadline,asc',
      ),
    );
  });

  it('describes an empty board lane separately from an empty project', async () => {
    vi.spyOn(taskApi, 'list').mockImplementation((_projectId, _page, filters) => {
      const status = filters.status as TaskStatus;
      return Promise.resolve(status === 'TODO' ? page([makeTask(21, 'TODO')]) : page([]));
    });
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query.includes('max-width') ? false : false,
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }));
    setup();

    expect(await screen.findByRole('heading', { name: 'To do' })).toBeTruthy();
    const reviewLane = screen.getByRole('heading', { name: 'Leader review' }).closest('.cf-task-lane');
    expect(reviewLane?.querySelector('.cf-task-lane-empty')?.textContent).toBe('No tasks in this column.');
    expect(screen.queryByText('There are no tasks in this project yet.')).toBeNull();
  });

  it('describes a filtered empty board lane separately from other matching lanes', async () => {
    const list = vi.spyOn(taskApi, 'list').mockImplementation((_projectId, _page, filters) => {
      const status = filters.status as TaskStatus;
      return Promise.resolve(status === 'TODO' ? page([makeTask(21, 'TODO', { priority: 'HIGH' })]) : page([]));
    });
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: query.includes('max-width') ? false : false,
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }));
    setup();
    await screen.findByRole('heading', { name: 'Leader review' });
    fireEvent.change(screen.getByLabelText('Priority'), { target: { value: 'HIGH' } });
    await waitFor(() =>
      expect(list).toHaveBeenCalledWith(
        project.id,
        0,
        expect.objectContaining({ priority: 'HIGH', status: 'REVIEW' }),
        expect.any(AbortSignal),
        'deadline,asc',
      ),
    );

    const reviewLane = screen.getByRole('heading', { name: 'Leader review' }).closest('.cf-task-lane');
    expect(reviewLane?.querySelector('.cf-task-lane-empty')?.textContent).toBe('No tasks in this column.');
    expect(reviewLane?.textContent).not.toContain('No tasks match these filters.');
  });

  it('provides the empty-column message in kk, ru, and en', () => {
    expect(taskText('kk', 'noTasksInColumn')).toBe('Бұл бағанда тапсырмалар жоқ.');
    expect(taskText('ru', 'noTasksInColumn')).toBe('В этой колонке нет задач.');
    expect(taskText('en', 'noTasksInColumn')).toBe('No tasks in this column.');
  });

  it('shows the list by default on narrow screens and reports only the server page total', async () => {
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'TODO')], 31));
    setup();
    expect(await screen.findByText('Task 21')).toBeTruthy();
    expect(screen.getByText(/31 tasks/)).toBeTruthy();
    expect(screen.getByText(/1–20 of 31/)).toBeTruthy();
  });

  it('keeps file uploads enabled for an assigned mentor when task editing is disabled', async () => {
    const currentMentor: AccountDTO = { ...leader, id: 22, role: 'MENTOR', firstName: 'Mira', lastName: 'Mentor' };
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(21, 'TODO'));
    setup(false, false, true, currentMentor, { ...project, mentorId: currentMentor.id });
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));

    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Edit task' })).toBeNull();
  });

  it('keeps eligible student uploads available in SUBMITTED while task editing remains disabled', async () => {
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(21, 'TODO'));
    setup(false, true, true, leader, { ...project, status: 'SUBMITTED' });
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));

    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Edit task' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Create task' })).toBeNull();
  });

  it('keeps an edited task draft after a 409 and does not replace the expected version silently', async () => {
    const update = vi.spyOn(taskApi, 'update').mockRejectedValue({ isAxiosError: true, response: { status: 409 } });
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.spyOn(taskApi, 'get').mockImplementation(() =>
      Promise.resolve(update.mock.calls.length === 0 ? makeTask(21, 'TODO') : makeTask(21, 'TODO', { title: 'Server title', version: 2 })),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    const title = await screen.findByLabelText('Task title');
    fireEvent.change(title, { target: { value: 'My edited title' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));

    await waitFor(() => expect(update).toHaveBeenCalledWith(21, expect.objectContaining({ title: 'My edited title', expectedVersion: 1 })));
    expect((screen.getByLabelText('Task title') as HTMLInputElement).value).toBe('My edited title');
    expect(await screen.findByText(/This item changed/)).toBeTruthy();
    expect(screen.getByText('Server title')).toBeTruthy();
  });

  it('does not treat a matching title as proof that an unknown create succeeded', async () => {
    const create = vi.spyOn(taskApi, 'create').mockRejectedValue(new Error('connection lost'));
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(99, 'TODO', { title: 'Repeated title' })], 1));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Create task' }));
    fireEvent.change(await screen.findByLabelText('Task title'), { target: { value: 'Repeated title' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Description' } });
    fireEvent.change(screen.getByLabelText('Assignee', { selector: '#cf-task-assignee' }), { target: { value: '12' } });
    fireEvent.change(screen.getByLabelText('Deadline'), { target: { value: '2026-10-22' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create task' }));

    expect(await screen.findByText(/result is unknown/i)).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Create task' }) as HTMLButtonElement).disabled).toBe(true);
    expect(create).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Repeated title')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Refresh the full task list' }));
    expect(await screen.findByRole('button', { name: 'I checked the list; allow another create' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'I checked the list; allow another create' }));
    await waitFor(() => expect((screen.getByRole('button', { name: 'Create task' }) as HTMLButtonElement).disabled).toBe(false));
    expect(create).toHaveBeenCalledTimes(1);
  });

  it('keeps REVIEW detail history immutable and only offers leader review decisions', async () => {
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'REVIEW')]));
    vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(21, 'REVIEW'));
    vi.spyOn(taskApi, 'history').mockResolvedValue([
      ...history,
      {
        id: 2,
        taskId: 21,
        eventType: 'STATUS_CHANGED',
        actor: member,
        previousStatus: 'IN_PROGRESS',
        newStatus: 'REVIEW',
        occurredAt: '2026-10-13T08:00:00Z',
      },
    ]);
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    expect((await screen.findAllByText('Bota Member')).length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: 'Approve task' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Return for rework' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Edit task' })).toBeNull();
  });

  it('opens a valid deep-linked task outside the current page and filters, then closes without dropping other query params', async () => {
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([]));
    vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(99, 'TODO'));
    setup(true, true, false, leader, project, '/projects/7/tasks?task=99&keep=preserved&view=list');

    expect(await screen.findByRole('heading', { name: 'Task 99' })).toBeTruthy();
    expect(taskApi.get).toHaveBeenCalledWith(99, expect.any(AbortSignal));
    fireEvent.click(screen.getByRole('button', { name: 'Back to tasks' }));

    await waitFor(() => expect(screen.getByTestId('search-params').textContent).toBe('keep=preserved&view=list'));
    expect(screen.queryByRole('heading', { name: 'Task 99' })).toBeNull();
  });

  it('does not open a task fetched from a different project', async () => {
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.spyOn(taskApi, 'get').mockResolvedValue(makeTask(99, 'TODO', { projectId: 8, title: 'Foreign project task' }));
    setup(true, true, false, leader, project, '/projects/7/tasks?task=99');

    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Foreign project task' })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Task 21' })).toBeNull();
  });

  it('ignores a late deep-link response after the task query changes', async () => {
    const first = deferred<TaskDTO>();
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([]));
    vi.spyOn(taskApi, 'get').mockImplementation(id => (id === 101 ? first.promise : Promise.resolve(makeTask(id, 'TODO'))));
    setup(true, true, false, leader, project, '/projects/7/tasks?task=101&keep=old');

    await waitFor(() => expect(taskApi.get).toHaveBeenCalledWith(101, expect.any(AbortSignal)));
    fireEvent.click(screen.getByRole('button', { name: 'Change task query' }));
    expect(await screen.findByRole('heading', { name: 'Task 202' })).toBeTruthy();
    first.resolve(makeTask(101, 'TODO', { title: 'Stale private task' }));

    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Stale private task' })).toBeNull());
    expect(screen.getByRole('heading', { name: 'Task 202' })).toBeTruthy();
  });

  it('ignores a late response from the previous project after a project change', async () => {
    const first = deferred<TaskDTO>();
    const changedProject = { ...project, id: 8, title: 'New project' };
    let callCount = 0;
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([]));
    vi.spyOn(taskApi, 'get').mockImplementation(() => {
      callCount += 1;
      return callCount === 1 ? first.promise : Promise.resolve(makeTask(101, 'TODO', { projectId: 8 }));
    });
    const view = setup(true, true, false, leader, project, '/projects/7/tasks?task=101');

    await waitFor(() => expect(taskApi.get).toHaveBeenCalledTimes(1));
    view.renderProject(changedProject);
    expect(await screen.findByRole('heading', { name: 'Task 101' })).toBeTruthy();
    first.resolve(makeTask(101, 'TODO', { title: 'Previous project secret' }));

    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Previous project secret' })).toBeNull());
    expect(screen.getByRole('heading', { name: 'Task 101' })).toBeTruthy();
  });

  it('ignores a late response from the previous account session', async () => {
    const first = deferred<TaskDTO>();
    const anotherAccount: AccountDTO = { ...leader, id: 13, firstName: 'Dani', lastName: 'Student' };
    let callCount = 0;
    vi.spyOn(taskApi, 'list').mockResolvedValue(page([]));
    vi.spyOn(taskApi, 'get').mockImplementation(() => {
      callCount += 1;
      return callCount === 1 ? first.promise : Promise.resolve(makeTask(101, 'TODO', { title: 'Current account task' }));
    });
    const view = setup(true, true, false, leader, project, '/projects/7/tasks?task=101');

    await waitFor(() => expect(taskApi.get).toHaveBeenCalledTimes(1));
    act(() => view.store.dispatch(accountUpdated({ account: anotherAccount, sessionEpoch: getAuthSessionEpoch() })));
    expect(await screen.findByRole('heading', { name: 'Current account task' })).toBeTruthy();
    first.resolve(makeTask(101, 'TODO', { title: 'Previous account secret' }));

    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Previous account secret' })).toBeNull());
    expect(screen.getByRole('heading', { name: 'Current account task' })).toBeTruthy();
  });

  it('does not request an invalid or unsafe task query value', async () => {
    setup(true, true, false, leader, project, '/projects/7/tasks?task=9007199254740992');

    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(taskApi.get).not.toHaveBeenCalled();
    expect(screen.queryByRole('heading', { name: 'Task 21' })).toBeNull();
  });
});
