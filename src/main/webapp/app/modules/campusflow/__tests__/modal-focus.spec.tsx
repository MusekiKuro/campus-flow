import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import type {
  AccountDTO,
  PageProjectSummaryDTO,
  ProjectDTO,
  TaskDTO,
  TaskHistoryDTO,
  TeamDTO,
  TeamMemberDTO,
  UserSummaryDTO,
} from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { TaskDetail } from '../tasks/task-detail';
import { taskApi } from '../tasks/task-api';
import { discussionApi } from '../discussion/discussion-api';
import { attachmentApi } from '../attachments/attachment-api';
import { projectApi } from '../projects/project-api';
import { AdminTeams } from '../admin/admin-teams';
import { adminApi } from '../admin/admin-api';

const account: AccountDTO = {
  id: 11,
  firstName: 'Aida',
  lastName: 'Leader',
  email: 'aida@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Field study',
  description: 'Research tasks',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-10-30',
  createdByUserId: account.id,
  problemFlag: false,
  submissionNumber: 0,
  version: 2,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const assignee: UserSummaryDTO = { id: 12, firstName: 'Bota', lastName: 'Member' };
const task: TaskDTO = {
  id: 21,
  projectId: project.id,
  title: 'Prepare field notes',
  description: 'Collect the notes',
  assignee,
  status: 'TODO',
  priority: 'MEDIUM',
  deadline: '2026-10-22',
  createdByUserId: account.id,
  overdue: false,
  version: 1,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const taskHistory: TaskHistoryDTO[] = [
  {
    id: 1,
    taskId: task.id,
    eventType: 'CREATED',
    actor: { id: account.id, firstName: account.firstName, lastName: account.lastName },
    newStatus: 'TODO',
    occurredAt: '2026-10-12T08:00:00Z',
  },
];
const team: TeamDTO = {
  id: 3,
  name: 'Orbit',
  description: 'Science team',
  leaderId: 11,
  memberCount: 1,
  version: 4,
  createdAt: '2026-10-10T08:00:00Z',
};
const closedTeam: TeamDTO = { ...team, leaderId: undefined, memberCount: 0, version: 5, closedAt: '2026-10-14T08:00:00Z' };
const admin: AccountDTO = { ...account, id: 7, role: 'ADMIN', email: 'admin@example.test' };
const leader: TeamMemberDTO = {
  id: 31,
  teamId: team.id,
  user: { id: 11, firstName: 'Dana', lastName: 'Leader' },
  role: 'LEADER',
  joinedAt: '2026-10-10T08:00:00Z',
  version: 1,
};
const emptyProjectPage: PageProjectSummaryDTO = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };
const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(yes => {
    resolve = yes;
  });
  return { promise, resolve };
};
const httpFailure = (status: number) => Object.assign(new Error(`HTTP ${status}`), { isAxiosError: true, response: { status } });
const tabIsPrevented = () => {
  const event = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
  document.dispatchEvent(event);
  return event.defaultPrevented;
};

const storeFor = (currentAccount: AccountDTO) =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: currentAccount, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });

const AdminHarness = () => (
  <MemoryRouter>
    <Provider store={storeFor(admin)}>
      <AdminTeams />
    </Provider>
  </MemoryRouter>
);

const taskTree = (store: ReturnType<typeof storeFor>, currentTask = task) => (
  <>
    <button type="button">Outside action</button>
    <Provider store={store}>
      <MemoryRouter>
        <TaskDetail
          project={project}
          task={currentTask}
          canWrite
          isLeader={false}
          participants={[account, assignee]}
          onClose={vi.fn()}
          onChanged={vi.fn()}
        />
      </MemoryRouter>
    </Provider>
  </>
);

const renderTask = () => {
  draftState.activate(account.id);
  const store = storeFor(account);
  const view = render(taskTree(store));
  return { ...view, store, rerenderTask: (currentTask: TaskDTO) => view.rerender(taskTree(store, currentTask)) };
};

const openTaskDeleteDialog = async () => {
  const trigger = await screen.findByRole('button', { name: 'Delete task' });
  fireEvent.click(trigger);
  return { trigger, dialog: await screen.findByRole('alertdialog') };
};

const openAdminCloseDialog = async () => {
  fireEvent.click(await screen.findByRole('button', { name: 'Open Orbit' }));
  const trigger = await screen.findByRole('button', { name: 'Close team' });
  fireEvent.click(trigger);
  return { trigger, dialog: await screen.findByRole('dialog') };
};

beforeEach(() => {
  vi.spyOn(taskApi, 'get').mockResolvedValue(task);
  vi.spyOn(taskApi, 'history').mockResolvedValue(taskHistory);
  vi.spyOn(taskApi, 'remove').mockResolvedValue();
  vi.spyOn(discussionApi, 'comments').mockResolvedValue([]);
  vi.spyOn(discussionApi, 'project').mockResolvedValue(project);
  vi.spyOn(attachmentApi, 'list').mockResolvedValue([]);
  vi.spyOn(adminApi, 'teams').mockResolvedValue([team]);
  vi.spyOn(adminApi, 'teamMembers').mockResolvedValue([leader]);
  vi.spyOn(adminApi, 'closeTeam').mockResolvedValue(closedTeam);
  vi.spyOn(projectApi, 'list').mockResolvedValue(emptyProjectPage);
});

afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
});

describe('confirmation dialog keyboard focus', () => {
  it('contains task deletion focus, dismisses safely, and keeps the dialog through a pending delete', async () => {
    const pendingDelete = deferred<void>();
    vi.mocked(taskApi.remove).mockReturnValue(pendingDelete.promise);
    renderTask();
    const { trigger, dialog } = await openTaskDeleteDialog();
    const confirm = screen.getByRole('button', { name: 'Confirm' });
    const cancel = screen.getByRole('button', { name: 'Cancel' });

    expect(cancel).toBe(document.activeElement);
    fireEvent.keyDown(cancel, { key: 'Tab' });
    expect(confirm).toBe(document.activeElement);
    fireEvent.keyDown(confirm, { key: 'Tab', shiftKey: true });
    expect(cancel).toBe(document.activeElement);
    (screen.getByRole('button', { name: 'Outside action' }) as HTMLButtonElement).focus();
    expect(dialog.contains(document.activeElement)).toBe(true);

    fireEvent.keyDown(cancel, { key: 'Escape' });
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(trigger).toBe(document.activeElement);

    fireEvent.click(trigger);
    expect(await screen.findByRole('alertdialog')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(trigger).toBe(document.activeElement);

    fireEvent.click(trigger);
    fireEvent.click(await screen.findByRole('button', { name: 'Confirm' }));
    await waitFor(() => expect(taskApi.remove).toHaveBeenCalledOnce());
    const pendingDialog = screen.getByRole('alertdialog');
    expect(pendingDialog.getAttribute('aria-busy')).toBe('true');
    expect((screen.getByRole('button', { name: 'Confirm' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Cancel' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.keyDown(document, { key: 'Tab' });
    expect(pendingDialog.contains(document.activeElement)).toBe(true);
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(pendingDialog.isConnected).toBe(true);

    act(() => pendingDelete.resolve());
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull());
  });

  it('contains admin team closure focus, dismisses safely, and keeps the dialog through a pending close', async () => {
    const pendingClose = deferred<TeamDTO>();
    vi.mocked(adminApi.teams).mockResolvedValueOnce([team]).mockResolvedValue([closedTeam]);
    vi.mocked(adminApi.closeTeam).mockReturnValue(pendingClose.promise);
    render(<AdminHarness />);
    const { trigger, dialog } = await openAdminCloseDialog();
    const cancel = screen.getByRole('button', { name: 'Cancel' });
    const confirm = screen.getByRole('button', { name: 'Confirm close' });

    expect(cancel).toBe(document.activeElement);
    fireEvent.keyDown(cancel, { key: 'Tab', shiftKey: true });
    expect(confirm).toBe(document.activeElement);
    fireEvent.keyDown(confirm, { key: 'Tab' });
    expect(cancel).toBe(document.activeElement);
    (await screen.findByRole('button', { name: 'Open Orbit' })).focus();
    expect(dialog.contains(document.activeElement)).toBe(true);

    fireEvent.keyDown(cancel, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(trigger).toBe(document.activeElement);

    fireEvent.click(trigger);
    expect(await screen.findByRole('dialog')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(trigger).toBe(document.activeElement);

    fireEvent.click(trigger);
    fireEvent.click(await screen.findByRole('button', { name: 'Confirm close' }));
    await waitFor(() => expect(adminApi.closeTeam).toHaveBeenCalledOnce());
    const pendingDialog = screen.getByRole('dialog');
    expect(pendingDialog.getAttribute('aria-busy')).toBe('true');
    expect((screen.getByRole('button', { name: 'Confirm close' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Cancel' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.keyDown(document, { key: 'Tab' });
    expect(pendingDialog.contains(document.activeElement)).toBe(true);
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(pendingDialog.isConnected).toBe(true);

    act(() => pendingClose.resolve(closedTeam));
    await screen.findByText('Team closed.');
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('closes the task confirmation after a version conflict and exposes the readback state without a stale focus trap', async () => {
    vi.mocked(taskApi.remove).mockRejectedValue(httpFailure(409));
    vi.mocked(taskApi.get)
      .mockResolvedValueOnce(task)
      .mockResolvedValue({ ...task, version: task.version + 1, title: 'Current server title' });
    const view = renderTask();
    await openTaskDeleteDialog();

    fireEvent.click(await screen.findByRole('button', { name: 'Confirm' }));

    expect(await screen.findByText(/This item changed on the server/)).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(tabIsPrevented()).toBe(false);
    view.unmount();
  });

  it.each([
    [401, 'Your session has expired. Sign in again.'],
    [403, 'You do not have access to this page.'],
  ])('releases task focus after terminal delete denial %s', async (status, message) => {
    vi.mocked(taskApi.remove).mockRejectedValue(httpFailure(status));
    renderTask();
    await openTaskDeleteDialog();

    fireEvent.click(await screen.findByRole('button', { name: 'Confirm' }));

    expect(await screen.findByText(message)).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(tabIsPrevented()).toBe(false);
  });

  it('releases task focus when an unknown delete cannot be reconciled', async () => {
    vi.mocked(taskApi.remove).mockRejectedValue(httpFailure(500));
    vi.spyOn(taskApi, 'list').mockRejectedValue(httpFailure(403));
    renderTask();
    await openTaskDeleteDialog();

    fireEvent.click(await screen.findByRole('button', { name: 'Confirm' }));

    expect(await screen.findByText(/The save result is unknown/)).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(tabIsPrevented()).toBe(false);
  });

  it('does not carry an open delete confirmation to another task detail key', async () => {
    vi.mocked(taskApi.get)
      .mockResolvedValueOnce(task)
      .mockResolvedValue({ ...task, id: task.id + 1, title: 'Another task' });
    const view = renderTask();
    await openTaskDeleteDialog();

    view.rerenderTask({ ...task, id: task.id + 1, title: 'Another task' });

    expect(await screen.findByRole('heading', { name: 'Another task' })).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(tabIsPrevented()).toBe(false);
    view.unmount();
  });

  it('does not carry an open delete confirmation to a new account identity', async () => {
    const view = renderTask();
    await openTaskDeleteDialog();

    act(() =>
      view.store.dispatch(accountUpdated({ account: { ...account, id: 13, firstName: 'Other' }, sessionEpoch: getAuthSessionEpoch() })),
    );

    expect(await screen.findByRole('heading', { name: task.title })).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(tabIsPrevented()).toBe(false);
    view.unmount();
  });
});
