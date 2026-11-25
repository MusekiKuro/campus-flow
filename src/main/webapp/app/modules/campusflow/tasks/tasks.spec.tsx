import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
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

  it('returns the task list to the remaining page when a later page disappears', async () => {
    let reduced = false;
    const list = vi.mocked(taskApi.list).mockImplementation((_projectId, requestedPage) => {
      if (requestedPage === 1) {
        reduced = true;
        return Promise.resolve(page([], 5, 1));
      }
      const title = reduced ? 'Remaining list task' : 'Earlier list task';
      return Promise.resolve(page([makeTask(21, 'TODO', { title })], reduced ? 5 : 25, 0));
    });
    setup();

    expect(await screen.findByRole('button', { name: 'Earlier list task' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    expect(await screen.findByRole('button', { name: 'Remaining list task' })).toBeTruthy();
    expect(list).toHaveBeenCalledWith(project.id, 1, {}, expect.any(AbortSignal), 'deadline,asc');
    expect(list).toHaveBeenLastCalledWith(project.id, 0, {}, expect.any(AbortSignal), 'deadline,asc');
    expect(screen.queryByText('There are no tasks in this project yet.')).toBeNull();
  });

  it('returns only an emptied board lane to its last page and preserves another lane page', async () => {
    let reduced = false;
    const list = vi.mocked(taskApi.list).mockImplementation((_projectId, requestedPage, filters) => {
      const status = filters.status as TaskStatus;
      if (status === 'TODO') {
        if (requestedPage === 2) {
          reduced = true;
          return Promise.resolve(page([], 21, 2));
        }
        const title = requestedPage === 0 ? 'First to-do task' : reduced ? 'Remaining to-do task' : 'Second-page to-do task';
        return Promise.resolve(page([makeTask(21 + requestedPage, status, { title })], reduced ? 21 : 41, requestedPage));
      }
      if (status === 'IN_PROGRESS') {
        const title = requestedPage === 0 ? 'First in-progress task' : 'Second-page in-progress task';
        return Promise.resolve(page([makeTask(31 + requestedPage, status, { title })], 41, requestedPage));
      }
      return Promise.resolve(page([], 0, requestedPage));
    });
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: false,
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    }));
    setup();

    expect(await screen.findByRole('button', { name: 'First to-do task' })).toBeTruthy();
    const lane = (name: string) => screen.getByRole('heading', { name }).closest('.cf-task-lane') as HTMLElement;
    fireEvent.click(within(lane('To do')).getByRole('button', { name: 'Next' }));
    expect(await screen.findByRole('button', { name: 'Second-page to-do task' })).toBeTruthy();
    fireEvent.click(within(lane('In progress')).getByRole('button', { name: 'Next' }));
    expect(await screen.findByRole('button', { name: 'Second-page in-progress task' })).toBeTruthy();
    fireEvent.click(within(lane('To do')).getByRole('button', { name: 'Next' }));

    expect(await screen.findByRole('button', { name: 'Remaining to-do task' })).toBeTruthy();
    expect(within(lane('To do')).getByText('Page 2 of 2')).toBeTruthy();
    expect(within(lane('In progress')).getByRole('button', { name: 'Second-page in-progress task' })).toBeTruthy();
    expect(within(lane('In progress')).getByText('Page 2 of 3')).toBeTruthy();
    expect(list).toHaveBeenCalledWith(project.id, 2, { status: 'TODO' }, expect.any(AbortSignal), 'deadline,asc');
    expect(list).toHaveBeenCalledWith(project.id, 1, { status: 'IN_PROGRESS' }, expect.any(AbortSignal), 'deadline,asc');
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

  it('saves task edits with the current version and displays the server response', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.update).mockResolvedValue(makeTask(21, 'TODO', { title: 'Revised task', version: 2 }));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Task title'), { target: { value: 'Revised task' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    await waitFor(() =>
      expect(taskApi.update).toHaveBeenCalledWith(21, expect.objectContaining({ title: 'Revised task', expectedVersion: 1 })),
    );
    expect(await screen.findByText('Task saved.')).toBeTruthy();
  });

  it('requires confirmation before deleting a task and uses its version', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Delete task' }));
    expect(taskApi.remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }));
    await waitFor(() => expect(taskApi.remove).toHaveBeenCalledWith(21, 1));
    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Task details' })).toBeNull());
  });

  it('starts an assigned task with its current version', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Start work' }));
    await waitFor(() => expect(taskApi.action).toHaveBeenCalledWith(21, 'start', { expectedVersion: 1 }));
    expect(await screen.findByText('Task status updated.')).toBeTruthy();
  });

  it('requires a reason before returning a task for rework', async () => {
    const review = makeTask(21, 'REVIEW');
    vi.mocked(taskApi.list).mockResolvedValue(page([review]));
    vi.mocked(taskApi.get).mockResolvedValue(review);
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Return for rework' }));
    fireEvent.submit(screen.getByLabelText('Reason').closest('form')!);
    expect(await screen.findByText('Enter a reason to continue.')).toBeTruthy();
    expect(taskApi.action).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Please add citations.' } });
    fireEvent.submit(screen.getByLabelText('Reason').closest('form')!);
    await waitFor(() => expect(taskApi.action).toHaveBeenCalledWith(21, 'return', { expectedVersion: 1, reason: 'Please add citations.' }));
  });

  it('does not save an empty task title and leaves the draft editable', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Task title'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    expect(await screen.findByText('This field is required.')).toBeTruthy();
    expect(taskApi.update).not.toHaveBeenCalled();
  });

  it('reconciles an uncertain edit against the server without submitting it again', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.update).mockRejectedValue(new Error('connection lost'));
    vi.mocked(taskApi.get).mockImplementation(() =>
      Promise.resolve(
        vi.mocked(taskApi.update).mock.calls.length
          ? makeTask(21, 'TODO', { title: 'Reconciled title', version: 2 })
          : makeTask(21, 'TODO'),
      ),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Task title'), { target: { value: 'Reconciled title' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    expect(await screen.findByText('Task saved.')).toBeTruthy();
    expect(taskApi.update).toHaveBeenCalledOnce();
  });

  it('keeps the edit draft when a failed request did not change the server version', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.update).mockRejectedValue(new Error('connection lost'));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Task title'), { target: { value: 'Still my draft' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    await waitFor(() => expect(taskApi.update).toHaveBeenCalledOnce());
    expect(((await screen.findByLabelText('Task title')) as HTMLInputElement).value).toBe('Still my draft');
    expect(taskApi.update).toHaveBeenCalledOnce();
  });

  it('keeps a draft and offers the current server version after a conflicting edit', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.update).mockRejectedValue({ isAxiosError: true, response: { status: 409 } });
    vi.mocked(taskApi.get).mockImplementation(() =>
      Promise.resolve(
        vi.mocked(taskApi.update).mock.calls.length ? makeTask(21, 'TODO', { title: 'Server version', version: 2 }) : makeTask(21, 'TODO'),
      ),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Task title'), { target: { value: 'Local draft' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    fireEvent.click((await screen.findAllByRole('button', { name: 'Use current server values' }))[0]);
    expect((screen.getByLabelText('Task title') as HTMLInputElement).value).toBe('Server version');
    expect(taskApi.update).toHaveBeenCalledOnce();
  });

  it('reconciles an uncertain task deletion against the complete server list', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.remove).mockImplementation(() => {
      vi.mocked(taskApi.list).mockResolvedValue(page([]));
      return Promise.reject(new Error('connection lost'));
    });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Delete task' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }));
    await waitFor(() => expect(taskApi.remove).toHaveBeenCalledOnce());
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Back to tasks' })).toBeNull());
    expect(taskApi.list).toHaveBeenCalledWith(7, 0, {}, expect.any(AbortSignal), 'id,asc', 100);
  });

  it('keeps a task when readback shows an uncertain deletion did not change it', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.remove).mockRejectedValue(new Error('connection lost'));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Delete task' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }));
    await waitFor(() => expect(taskApi.list).toHaveBeenCalledWith(7, 0, {}, expect.any(AbortSignal), 'id,asc', 100));
    expect(await screen.findByRole('button', { name: 'Delete task' })).toBeTruthy();
    expect(taskApi.remove).toHaveBeenCalledOnce();
  });

  it('confirms an uncertain status change from the task history without sending it again', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(taskApi.get).mockImplementation(() =>
      Promise.resolve(vi.mocked(taskApi.action).mock.calls.length ? makeTask(21, 'IN_PROGRESS', { version: 2 }) : makeTask(21, 'TODO')),
    );
    vi.mocked(taskApi.history).mockImplementation(() =>
      Promise.resolve(
        vi.mocked(taskApi.action).mock.calls.length
          ? [
              ...history,
              {
                id: 2,
                taskId: 21,
                eventType: 'STATUS_CHANGED',
                actor: { id: leader.id, firstName: leader.firstName, lastName: leader.lastName },
                previousStatus: 'TODO',
                newStatus: 'IN_PROGRESS',
                occurredAt: new Date().toISOString(),
              },
            ]
          : history,
      ),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Start work' }));
    expect(await screen.findByText('Task status updated.')).toBeTruthy();
    expect(taskApi.action).toHaveBeenCalledOnce();
  });

  it('keeps an uncertain status change blocked when server data changed without matching history', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(taskApi.get).mockImplementation(() =>
      Promise.resolve(vi.mocked(taskApi.action).mock.calls.length ? makeTask(21, 'IN_PROGRESS', { version: 2 }) : makeTask(21, 'TODO')),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Start work' }));
    expect(await screen.findByText('The save result is unknown. Check the current task before trying again.')).toBeTruthy();
    expect(taskApi.action).toHaveBeenCalledOnce();
  });

  it('reloads the task after a conflicting status change without repeating it', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.action).mockRejectedValue({ isAxiosError: true, response: { status: 409 } });
    vi.mocked(taskApi.get).mockImplementation(() =>
      Promise.resolve(vi.mocked(taskApi.action).mock.calls.length ? makeTask(21, 'IN_PROGRESS', { version: 2 }) : makeTask(21, 'TODO')),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Start work' }));
    expect(await screen.findByText(/This item changed on the server/)).toBeTruthy();
    expect(taskApi.action).toHaveBeenCalledOnce();
    expect(taskApi.get).toHaveBeenCalled();
  });

  it('clears task details when access is revoked during an edit', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.update).mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Task title'), { target: { value: 'Private draft' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    await waitFor(() => expect(screen.queryByLabelText('Task title')).toBeNull());
    expect(screen.queryByText('Task description')).toBeNull();
    expect(taskApi.update).toHaveBeenCalledOnce();
  });

  it('does not show task data when a detail response is for another project', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.get).mockResolvedValue(makeTask(21, 'TODO', { projectId: 999 }));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    await waitFor(() => expect(screen.queryByText('Task description')).toBeNull());
    expect(screen.queryByRole('button', { name: 'Edit task' })).toBeNull();
  });

  it('uses the assignment endpoint when only the task assignee changes', async () => {
    vi.mocked(taskApi.list).mockResolvedValue(page([makeTask(21, 'TODO')]));
    vi.mocked(taskApi.assign).mockResolvedValue(
      makeTask(21, 'TODO', { assignee: { id: 11, firstName: 'Aida', lastName: 'Leader' }, version: 2 }),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: /Task 21/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Edit task' }));
    fireEvent.change(screen.getByLabelText('Assignee', { selector: '#cf-task-assignee' }), { target: { value: '11' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save task' }));
    await waitFor(() => expect(taskApi.assign).toHaveBeenCalledWith(21, 11, 1));
    expect(taskApi.update).not.toHaveBeenCalled();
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
