import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AccountDTO, ProjectDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale from 'app/shared/reducers/locale';
import { teamApi } from '../teams/team-api';
import { projectApi } from './project-api';
import { ProjectDelete } from './project-delete';

const student: AccountDTO = {
  id: 11,
  firstName: 'Aida',
  lastName: 'Leader',
  email: 'leader@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};

const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Research project',
  description: 'Description',
  status: 'DRAFT',
  startDate: '2026-10-12',
  deadline: '2026-10-30',
  createdByUserId: student.id,
  problemFlag: false,
  submissionNumber: 0,
  version: 4,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};

const leaderRoster: TeamMemberDTO[] = [
  {
    id: 31,
    teamId: 3,
    user: { id: student.id, firstName: 'Aida', lastName: 'Leader' },
    role: 'LEADER',
    joinedAt: '2026-10-10T08:00:00Z',
    version: 1,
  },
];

const setup = (role: AccountDTO['role'] = 'STUDENT', isLeader = true, currentProject: ProjectDTO = project) => {
  const account = { ...student, role };
  const onChanged = vi.fn().mockResolvedValue(undefined);
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
  const tree = (value: ProjectDTO) => (
    <Provider store={store}>
      <MemoryRouter initialEntries={[`/projects/${value.id}/overview`]}>
        <Routes>
          <Route path="/projects/:id/overview" element={<ProjectDelete project={value} isLeader={isLeader} onChanged={onChanged} />} />
          <Route path="/projects" element={<p>Project list after deletion</p>} />
        </Routes>
      </MemoryRouter>
    </Provider>
  );
  const view = render(tree(currentProject));
  return { ...view, onChanged, rerenderProject: (value: ProjectDTO) => view.rerender(tree(value)) };
};

beforeEach(() => {
  vi.spyOn(projectApi, 'detail').mockResolvedValue(project);
  vi.spyOn(projectApi, 'remove').mockResolvedValue(undefined);
  vi.spyOn(teamApi, 'members').mockResolvedValue(leaderRoster);
});

afterEach(() => {
  vi.restoreAllMocks();
  advanceAuthSessionEpoch();
});

describe('project deletion', () => {
  it.each([
    ['student leader draft', 'STUDENT', true, 'DRAFT', true],
    ['student leader rejected', 'STUDENT', true, 'REJECTED', true],
    ['student leader in progress', 'STUDENT', true, 'IN_PROGRESS', false],
    ['student leader in review', 'STUDENT', true, 'REVIEW', false],
    ['student member draft', 'STUDENT', false, 'DRAFT', false],
    ['mentor draft', 'MENTOR', false, 'DRAFT', false],
    ['admin draft', 'ADMIN', false, 'DRAFT', true],
    ['admin in progress', 'ADMIN', false, 'IN_PROGRESS', true],
    ['admin in review', 'ADMIN', false, 'REVIEW', false],
    ['admin completed', 'ADMIN', false, 'COMPLETED', false],
  ] as const)('allows the correct role and project status: %s', (_label, role, isLeader, status, allowed) => {
    setup(role, isLeader, { ...project, status });
    expect(Boolean(screen.queryByRole('button', { name: 'Delete project' }))).toBe(allowed);
    expect(projectApi.remove).not.toHaveBeenCalled();
  });

  it('requires confirmation and lets the current leader cancel or delete with the confirmed version', async () => {
    setup();
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    expect(
      screen.getByText('Delete “Research project”? The project and its contents will no longer be available to participants.'),
    ).toBeTruthy();
    expect(projectApi.remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('button', { name: 'Confirm project deletion' })).toBeNull();
    expect(projectApi.remove).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));
    expect(await screen.findByText('Project list after deletion')).toBeTruthy();
    expect(projectApi.detail).toHaveBeenCalledWith(project.id);
    expect(teamApi.members).toHaveBeenCalledWith(project.teamId);
    expect(projectApi.remove).toHaveBeenCalledOnce();
    expect(projectApi.remove).toHaveBeenCalledWith(project.id, 4, undefined);
  });

  it('requires a nonblank admin reason and sends its trimmed value', async () => {
    const activeProject = { ...project, status: 'IN_PROGRESS' as const };
    vi.mocked(projectApi.detail).mockResolvedValue(activeProject);
    setup('ADMIN', false, activeProject);
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    const confirm = screen.getByRole('button', { name: 'Confirm project deletion' }) as HTMLButtonElement;
    const reason = screen.getByLabelText('Reason for deletion (required)') as HTMLTextAreaElement;
    expect(confirm.disabled).toBe(true);
    expect(reason.maxLength).toBe(10000);
    fireEvent.change(reason, { target: { value: '   ' } });
    expect(confirm.disabled).toBe(true);
    expect(projectApi.remove).not.toHaveBeenCalled();

    fireEvent.change(reason, { target: { value: '  Duplicate project  ' } });
    expect(confirm.disabled).toBe(false);
    fireEvent.click(confirm);
    expect(await screen.findByText('Project list after deletion')).toBeTruthy();
    expect(projectApi.remove).toHaveBeenCalledWith(project.id, 4, 'Duplicate project');
    expect(teamApi.members).not.toHaveBeenCalled();
  });

  it('requires a fresh confirmation after the server version changes', async () => {
    const updated = { ...project, version: 5 };
    vi.mocked(projectApi.detail).mockResolvedValue(updated);
    const view = setup();
    view.onChanged.mockImplementation(() => {
      view.rerenderProject(updated);
      return Promise.resolve();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));

    expect((await screen.findByRole('alert')).textContent).toContain('The project has changed.');
    expect(projectApi.remove).not.toHaveBeenCalled();
    expect((screen.getByRole('button', { name: 'Confirm project deletion' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Reload project data' }));
    await waitFor(() => expect(view.onChanged).toHaveBeenCalledOnce());
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Confirm project deletion' })).toBeNull());
    expect(projectApi.remove).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));
    expect(await screen.findByText('Project list after deletion')).toBeTruthy();
    expect(projectApi.remove).toHaveBeenCalledOnce();
    expect(projectApi.remove).toHaveBeenCalledWith(project.id, 5, undefined);
  });

  it('does not delete if the latest project status no longer permits it', async () => {
    vi.mocked(projectApi.detail).mockResolvedValue({ ...project, status: 'REVIEW' });
    setup();
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));
    expect((await screen.findByRole('alert')).textContent).toContain('The project has changed.');
    expect(projectApi.remove).not.toHaveBeenCalled();
  });

  it('does not delete when the current student is no longer the team leader', async () => {
    vi.mocked(teamApi.members).mockResolvedValue([{ ...leaderRoster[0], role: 'MEMBER' }]);
    setup();
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));
    expect((await screen.findByRole('alert')).textContent).toContain('You do not have access to this page.');
    expect(projectApi.remove).not.toHaveBeenCalled();
    expect((screen.getByRole('button', { name: 'Confirm project deletion' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it.each([
    ['conflict', { isAxiosError: true, response: { status: 409 } }, 'The project has changed.'],
    ['unknown result', { isAxiosError: true }, 'The deletion result is unknown.'],
  ])('blocks another submission after a deletion %s', async (_label, error, message) => {
    vi.mocked(projectApi.remove).mockRejectedValue(error);
    setup();
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));

    expect((await screen.findByRole('alert')).textContent).toContain(message);
    expect((screen.getByRole('button', { name: 'Confirm project deletion' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.submit(screen.getByRole('form', { name: 'Confirm project deletion' }));
    expect(projectApi.remove).toHaveBeenCalledOnce();
    expect(screen.getByRole('button', { name: 'Reload project data' })).toBeTruthy();
  });

  it('does not delete after the signed-in session changes while project details load', async () => {
    let resolve!: (value: ProjectDTO) => void;
    vi.mocked(projectApi.detail).mockReturnValue(
      new Promise(done => {
        resolve = done;
      }),
    );
    setup();
    fireEvent.click(screen.getByRole('button', { name: 'Delete project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));
    expect(projectApi.detail).toHaveBeenCalledOnce();
    advanceAuthSessionEpoch();
    await act(async () => {
      resolve(project);
      await Promise.resolve();
    });
    expect(teamApi.members).not.toHaveBeenCalled();
    expect(projectApi.remove).not.toHaveBeenCalled();
  });
});
