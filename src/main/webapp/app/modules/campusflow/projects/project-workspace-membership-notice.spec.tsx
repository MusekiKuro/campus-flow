import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router';
import type { AccountDTO, ProjectDTO, ProjectMemberDTO, ProjectSummaryDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { projectApi } from './project-api';
import { teamApi } from '../teams/team-api';
import { ProjectWorkspace } from './project-workspace';

const leaderAccount: AccountDTO = {
  id: 11,
  firstName: 'Alex',
  lastName: 'Leader',
  email: 'alex@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const memberAccount: AccountDTO = {
  ...leaderAccount,
  id: 12,
  firstName: 'Casey',
  lastName: 'Student',
  email: 'casey@example.test',
};
const projectFor = (id: number): ProjectDTO => ({
  id,
  teamId: 3,
  categoryId: 4,
  title: id === 7 ? 'Project' : 'Another project',
  description: 'Description',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-10-20',
  createdByUserId: 11,
  problemFlag: false,
  submissionNumber: 1,
  version: 5,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
});
const summaryFor = (id: number): ProjectSummaryDTO => ({
  id,
  teamId: 3,
  teamName: 'Math',
  categoryId: 4,
  title: id === 7 ? 'Project' : 'Another project',
  status: 'IN_PROGRESS',
  deadline: '2026-10-20',
  progressPercent: 0,
  version: 5,
});
const member: ProjectMemberDTO = {
  id: 41,
  projectId: 7,
  user: { id: memberAccount.id, firstName: memberAccount.firstName, lastName: memberAccount.lastName },
  joinedAt: '2026-10-12T08:00:00Z',
  version: 1,
};
const roster: TeamMemberDTO[] = [
  {
    id: 31,
    teamId: 3,
    user: { id: leaderAccount.id, firstName: leaderAccount.firstName, lastName: leaderAccount.lastName },
    role: 'LEADER',
    joinedAt: '2026-10-10T08:00:00Z',
    version: 1,
  },
  { id: 32, teamId: 3, user: member.user, role: 'MEMBER', joinedAt: '2026-10-11T08:00:00Z', version: 1 },
];

const ProjectNavigation = () => {
  const navigate = useNavigate();
  return (
    <>
      <button type="button" onClick={() => navigate('/projects/8/members')}>
        Open project 8
      </button>
      <button type="button" onClick={() => navigate('/projects/7/members')}>
        Return to project 7
      </button>
      <ProjectWorkspace />
    </>
  );
};

const setup = () => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: leaderAccount, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
  const view = render(
    <Provider store={store}>
      <MemoryRouter initialEntries={['/projects/7/members']}>
        <Routes>
          <Route path="/projects/:id/:tab" element={<ProjectNavigation />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
  return { ...view, store };
};

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(complete => {
    resolve = complete;
  });
  return { promise, resolve };
};

beforeEach(() => {
  vi.spyOn(projectApi, 'detail').mockImplementation(id => Promise.resolve(projectFor(id)));
  vi.spyOn(projectApi, 'summary').mockImplementation(id => Promise.resolve(summaryFor(id)));
  vi.spyOn(projectApi, 'members').mockImplementation(id => Promise.resolve(id === 7 ? [member] : []));
  vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
  vi.spyOn(projectApi, 'removeMember').mockResolvedValue();
  vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
});

afterEach(() => vi.restoreAllMocks());

const removeMember = async () => {
  const removeButton = await screen.findByRole('button', { name: 'Remove from project' });
  await act(async () => {
    fireEvent.click(removeButton);
    fireEvent.click(await screen.findByRole('button', { name: 'Confirm membership change' }));
  });
};

describe('project workspace membership success notice', () => {
  it('keeps the confirmed normal-removal notice through the parent workspace refresh', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockResolvedValue();
    const detail = vi.spyOn(projectApi, 'detail');
    vi.spyOn(projectApi, 'members').mockResolvedValueOnce([member]).mockResolvedValueOnce([member]).mockResolvedValue([]);
    setup();
    await screen.findByRole('button', { name: 'Remove from project' });
    const parentRefresh = deferred<ProjectDTO>();
    detail.mockImplementationOnce(() => parentRefresh.promise);

    await removeMember();

    await waitFor(() => expect(screen.queryByRole('heading', { level: 2, name: 'Members' })).toBeNull());
    await act(async () => {
      parentRefresh.resolve(projectFor(7));
      await parentRefresh.promise;
    });
    expect(await screen.findByText('Project member removed.')).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();
    await waitFor(() => expect(projectApi.members).toHaveBeenCalledTimes(4));
    expect(projectApi.members).toHaveBeenLastCalledWith(7, expect.any(AbortSignal));
  });

  it('keeps the notice after a lost DELETE response only when readback confirms removal, without retrying DELETE', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockRejectedValue(new Error('response lost'));
    const detail = vi.spyOn(projectApi, 'detail');
    vi.spyOn(projectApi, 'members')
      .mockResolvedValueOnce([member])
      .mockResolvedValueOnce([member])
      .mockResolvedValueOnce([])
      .mockResolvedValue([]);
    setup();
    await screen.findByRole('button', { name: 'Remove from project' });
    detail.mockImplementationOnce(id => Promise.resolve(projectFor(id)));
    const parentRefresh = deferred<ProjectDTO>();
    detail.mockImplementationOnce(() => parentRefresh.promise);

    await removeMember();

    await waitFor(() => expect(screen.queryByRole('heading', { level: 2, name: 'Members' })).toBeNull());
    await act(async () => {
      parentRefresh.resolve(projectFor(7));
      await parentRefresh.promise;
    });
    expect(await screen.findByText('Project member removed.')).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();
    await waitFor(() => expect(projectApi.members).toHaveBeenCalledTimes(5));
  });

  it('hides a prior notice after the project or signed-in account scope changes', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockResolvedValue();
    vi.spyOn(projectApi, 'members').mockResolvedValueOnce([member]).mockResolvedValueOnce([member]).mockResolvedValue([]);
    const { store } = setup();

    await removeMember();
    expect(await screen.findByText('Project member removed.')).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();

    fireEvent.click(screen.getByRole('button', { name: 'Open project 8' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Another project' })).toBeTruthy();
    expect(screen.queryByText('Project member removed.')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Return to project 7' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Project' })).toBeTruthy();
    expect(screen.queryByText('Project member removed.')).toBeNull();

    act(() => store.dispatch(accountUpdated({ account: memberAccount, sessionEpoch: getAuthSessionEpoch() })));
    await waitFor(() => expect(screen.queryByText('Project member removed.')).toBeNull());
  });

  it('does not show a success notice when lost-response readback itself fails', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockRejectedValue(new Error('response lost'));
    vi.spyOn(projectApi, 'members')
      .mockResolvedValueOnce([member])
      .mockResolvedValueOnce([member])
      .mockRejectedValueOnce(new Error('readback failed'));
    setup();

    await removeMember();

    expect(await screen.findByText(/membership change result is unknown/i)).toBeTruthy();
    expect(screen.queryByText('Project member removed.')).toBeNull();
    expect(remove).toHaveBeenCalledOnce();
  });
});
