import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import type { AccountDTO, PageProjectSummaryDTO, ProjectSummaryDTO, TeamDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale from 'app/shared/reducers/locale';
import { projectApi } from 'app/modules/campusflow/projects/project-api';
import { draftState } from '../shared/draft-state';
import { adminApi } from './admin-api';
import { AdminTeams } from './admin-teams';

const admin: AccountDTO = {
  id: 7,
  firstName: 'Aida',
  lastName: 'Admin',
  email: 'admin@example.test',
  role: 'ADMIN',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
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
const archivedTeam: TeamDTO = {
  ...closedTeam,
  id: 4,
  name: 'Archive',
  version: 8,
};
const leader: TeamMemberDTO = {
  id: 31,
  teamId: team.id,
  user: { id: 11, firstName: 'Dana', lastName: 'Leader' },
  role: 'LEADER',
  joinedAt: '2026-10-10T08:00:00Z',
  version: 1,
};
const member: TeamMemberDTO = {
  id: 32,
  teamId: team.id,
  user: { id: 12, firstName: 'Sam', lastName: 'Member' },
  role: 'MEMBER',
  joinedAt: '2026-10-11T08:00:00Z',
  version: 1,
};
const project = (
  id: number,
  status: ProjectSummaryDTO['status'] = 'COMPLETED',
  title = `Study ${id}`,
  teamId = team.id,
): ProjectSummaryDTO => ({
  id,
  teamId,
  teamName: teamId === archivedTeam.id ? archivedTeam.name : team.name,
  categoryId: 5,
  title,
  status,
  deadline: '2026-11-01',
  progressPercent: 100,
  version: 2,
});
const page = (
  content: ProjectSummaryDTO[],
  pageNumber = 0,
  totalElements = content.length,
  totalPages = content.length ? 1 : 0,
  size = 20,
): PageProjectSummaryDTO => ({ content, page: pageNumber, size, totalElements, totalPages });
const conflict = (code: string) => Object.assign(new Error('Conflict'), { isAxiosError: true, response: { status: 409, data: { code } } });
const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
};
const setup = (account = admin) => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
  draftState.activate(account.id);
  const view = render(
    <MemoryRouter>
      <Provider store={store}>
        <AdminTeams />
      </Provider>
    </MemoryRouter>,
  );
  return { ...view, store };
};
const openTeam = async (name = team.name) => {
  fireEvent.click(await screen.findByRole('button', { name: `Open ${name}` }));
};
const beginClose = async () => {
  fireEvent.click(await screen.findByRole('button', { name: 'Close team' }));
  expect(await screen.findByRole('dialog')).toBeTruthy();
};
const confirmClose = async () => {
  await beginClose();
  await act(async () => {
    fireEvent.click(screen.getByRole('button', { name: 'Confirm close' }));
    await new Promise(resolve => setTimeout(resolve, 0));
  });
};

beforeEach(() => {
  vi.spyOn(adminApi, 'teams').mockResolvedValue([team, archivedTeam]);
  vi.spyOn(adminApi, 'teamMembers').mockResolvedValue([leader]);
  vi.spyOn(adminApi, 'closeTeam').mockResolvedValue(closedTeam);
  vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(21)]));
});
afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
});

describe('ADMIN team closure and archive', () => {
  it('searches the canonical admin list and preserves the submitted query', async () => {
    const teams = vi.mocked(adminApi.teams);
    setup();
    await screen.findByRole('button', { name: 'Open Orbit' });
    fireEvent.change(screen.getByLabelText('Search teams'), { target: { value: '  Orbit  ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(teams).toHaveBeenLastCalledWith('Orbit', expect.any(AbortSignal)));
  });

  it('opens a closed archive without requesting the roster and links only returned completed projects', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValue([archivedTeam]);
    vi.spyOn(adminApi, 'teamMembers').mockRejectedValue(conflict('state.conflict'));
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(21, 'COMPLETED', 'Archived study', archivedTeam.id)]));
    setup();

    await openTeam('Archive');

    expect(await screen.findByRole('link', { name: 'Archived study' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
    expect(adminApi.teamMembers).not.toHaveBeenCalled();
    expect(projectApi.list).toHaveBeenCalledWith(0, { teamId: archivedTeam.id }, expect.any(AbortSignal));
  });

  it('shows actual active members and unfinished project blockers', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValue([{ ...team, memberCount: 2 }]);
    vi.spyOn(adminApi, 'teamMembers').mockResolvedValue([leader, member]);
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(22, 'IN_PROGRESS', 'Active study')]));
    setup();

    await openTeam();

    expect(await screen.findByText(/Sam Member/)).toBeTruthy();
    expect(screen.getByText('Active study')).toBeTruthy();
    expect(screen.getByText('In progress')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
  });

  it('blocks closure when more than one active team member remains, even if projects are complete', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValue([{ ...team, memberCount: 2 }]);
    vi.spyOn(adminApi, 'teamMembers').mockResolvedValue([leader, member]);
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(21)]));
    setup();
    await openTeam();

    expect(await screen.findByText('Team closure requires exactly one active member, and that member must be the leader.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
    expect(adminApi.closeTeam).not.toHaveBeenCalled();
  });

  it('does not enable closure when any project page is missing or inconsistent', async () => {
    vi.spyOn(projectApi, 'list')
      .mockResolvedValueOnce(page([project(21)], 0, 21, 2))
      .mockRejectedValueOnce(new Error('page unavailable'));
    setup();

    await openTeam();

    expect(await screen.findByText('Team project details could not be loaded.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
  });

  it('reads every stable project page before enabling closure', async () => {
    const firstRows = Array.from({ length: 20 }, (_, index) => project(100 + index));
    const list = vi
      .spyOn(projectApi, 'list')
      .mockResolvedValueOnce(page(firstRows, 0, 21, 2))
      .mockResolvedValueOnce(page([project(120, 'REVIEW', 'Final review work')], 1, 21, 2));
    setup();

    await openTeam();

    expect(await screen.findByText('Final review work')).toBeTruthy();
    expect(list).toHaveBeenCalledWith(0, { teamId: team.id }, expect.any(AbortSignal));
    expect(list).toHaveBeenCalledWith(1, { teamId: team.id }, expect.any(AbortSignal));
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
  });

  it('requires confirmation and cancel does not close the team', async () => {
    setup();
    await openTeam();
    await beginClose();
    expect(screen.getByText(/ends active team and project memberships/i)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));

    expect(screen.queryByRole('dialog')).toBeNull();
    expect(adminApi.closeTeam).not.toHaveBeenCalled();
  });

  it('allows a sole active leader to close a team with no projects', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValueOnce([team]).mockResolvedValueOnce([closedTeam]);
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([], 0, 0, 0));
    setup();
    await openTeam();

    expect(await screen.findByText('No projects are assigned to this team.')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Close team' })).toBeTruthy();
    await confirmClose();

    expect(adminApi.closeTeam).toHaveBeenCalledWith(team.id, team.version);
    expect(await screen.findByText('Team closed.')).toBeTruthy();
  });

  it('uses the loaded version and refreshes the closed archive without a closed-team roster request', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValueOnce([team]).mockResolvedValueOnce([closedTeam]);
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(21, 'COMPLETED', 'Archived study')]));
    setup();
    await openTeam();
    await confirmClose();

    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
    expect(adminApi.closeTeam).toHaveBeenCalledWith(team.id, team.version);
    expect(await screen.findByRole('link', { name: 'Archived study' })).toBeTruthy();
    expect(screen.getByText('Closed', { exact: true })).toBeTruthy();
    expect(adminApi.teams).toHaveBeenCalledTimes(2);
    expect(adminApi.teamMembers).toHaveBeenCalledOnce();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
  });

  it('preserves the selected team on 409 and requires a fresh eligible confirmation', async () => {
    vi.spyOn(adminApi, 'teams')
      .mockResolvedValueOnce([team])
      .mockResolvedValue([{ ...team, version: 5, memberCount: 2 }]);
    vi.spyOn(adminApi, 'teamMembers').mockResolvedValueOnce([leader]).mockResolvedValue([leader, member]);
    vi.spyOn(adminApi, 'closeTeam').mockRejectedValueOnce(conflict('state.conflict'));
    vi.spyOn(projectApi, 'list')
      .mockResolvedValueOnce(page([project(21)]))
      .mockResolvedValue(page([project(22, 'REVIEW', 'Returned study')]));
    setup();
    await openTeam();
    await confirmClose();

    expect(await screen.findByText('Returned study')).toBeTruthy();
    expect(screen.getByText('Sam Member')).toBeTruthy();
    expect(screen.getByText(/eligibility changed/i)).toBeTruthy();
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
  });

  it('confirms a lost close response only from a fresh closed admin row and does not retry', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValueOnce([team]).mockResolvedValueOnce([closedTeam]);
    vi.spyOn(adminApi, 'closeTeam').mockRejectedValueOnce(new Error('connection lost after write'));
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(21, 'COMPLETED', 'Archived study')]));
    setup();
    await openTeam();
    await confirmClose();

    expect(await screen.findByText('Team closed.')).toBeTruthy();
    expect(await screen.findByRole('link', { name: 'Archived study' })).toBeTruthy();
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
    expect(adminApi.teamMembers).toHaveBeenCalledOnce();
  });

  it('uses one unfiltered readback after a selected team is excluded by the submitted search', async () => {
    let unfilteredReads = 0;
    const readback = deferred<TeamDTO[]>();
    const teams = vi.spyOn(adminApi, 'teams').mockImplementation(query => {
      if (query === 'Missing') return Promise.resolve([]);
      unfilteredReads += 1;
      return unfilteredReads === 1 ? Promise.resolve([team]) : readback.promise;
    });
    vi.spyOn(adminApi, 'closeTeam').mockRejectedValueOnce(new Error('connection lost after write'));
    setup();
    await openTeam();
    fireEvent.change(screen.getByLabelText('Search teams'), { target: { value: 'Missing' } });
    fireEvent.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('No teams match this search.')).toBeTruthy();
    await confirmClose();

    await waitFor(() => expect(teams).toHaveBeenCalledTimes(3));
    expect(teams).toHaveBeenNthCalledWith(3, '', expect.any(AbortSignal));
    expect(screen.getByText('No teams match this search.')).toBeTruthy();
    expect((screen.getByLabelText('Search teams') as HTMLInputElement).value).toBe('Missing');
    await act(() => {
      readback.resolve([closedTeam]);
      return readback.promise.then(() => undefined);
    });

    expect(await screen.findByText('Team closed.')).toBeTruthy();
    expect(teams).toHaveBeenCalledTimes(3);
    expect(teams).toHaveBeenNthCalledWith(1, '', expect.any(AbortSignal));
    expect(teams).toHaveBeenNthCalledWith(2, 'Missing', expect.any(AbortSignal));
    expect((screen.getByLabelText('Search teams') as HTMLInputElement).value).toBe('Missing');
    expect(screen.getByText('No teams match this search.')).toBeTruthy();
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
  });

  it('reports closure without claiming archive verification when the fresh closed row has an incomplete project scan', async () => {
    vi.spyOn(adminApi, 'teams').mockResolvedValueOnce([team]).mockResolvedValueOnce([closedTeam]);
    vi.spyOn(adminApi, 'closeTeam').mockRejectedValueOnce(new Error('connection lost after write'));
    vi.spyOn(projectApi, 'list')
      .mockResolvedValueOnce(page([project(21)]))
      .mockResolvedValueOnce(page([project(22, 'COMPLETED', 'Unverified project')], 0, 2, 1));
    setup();
    await openTeam();
    await confirmClose();

    expect(await screen.findByText('Team closed.')).toBeTruthy();
    expect((await screen.findByRole('alert')).textContent).toBe('Team project details could not be loaded.');
    expect(screen.queryByText(/archive verified/i)).toBeNull();
    expect(projectApi.list).toHaveBeenCalledTimes(2);
  });

  it('keeps an unknown result locked when readback fails and the manual check never resubmits', async () => {
    vi.spyOn(adminApi, 'teams')
      .mockResolvedValueOnce([team])
      .mockRejectedValueOnce(new Error('admin list unavailable'))
      .mockResolvedValueOnce([team]);
    vi.spyOn(adminApi, 'teamMembers').mockResolvedValue([leader]);
    vi.spyOn(adminApi, 'closeTeam').mockRejectedValueOnce(new Error('write outcome unknown'));
    vi.spyOn(projectApi, 'list').mockResolvedValue(page([project(21)]));
    setup();
    await openTeam();
    await confirmClose();

    expect(await screen.findByText('The close result is unknown. Check current state before confirming again.')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Check current state' })).toBeTruthy();
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
    fireEvent.click(screen.getByRole('button', { name: 'Check current state' }));
    await waitFor(() => expect(adminApi.teams).toHaveBeenCalledTimes(3));
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
  });

  it('clears the confirmation and ignores a delayed close after same-account session rotation', async () => {
    const pending = deferred<TeamDTO>();
    vi.spyOn(adminApi, 'teams').mockResolvedValue([team]);
    vi.spyOn(adminApi, 'closeTeam').mockReturnValue(pending.promise);
    const view = setup();
    await openTeam();
    await confirmClose();
    await waitFor(() => expect(adminApi.closeTeam).toHaveBeenCalledOnce());

    advanceAuthSessionEpoch();
    act(() => view.store.dispatch(accountUpdated({ account: { ...admin }, sessionEpoch: getAuthSessionEpoch() })));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    await act(async () => {
      pending.resolve(closedTeam);
      await pending.promise;
    });

    expect(screen.queryByText('Team closed.')).toBeNull();
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
  });

  it('clears protected team details and ignores a delayed close after switching accounts', async () => {
    const pending = deferred<TeamDTO>();
    vi.spyOn(adminApi, 'teams').mockResolvedValue([team]);
    vi.spyOn(adminApi, 'closeTeam').mockReturnValue(pending.promise);
    const view = setup();
    await openTeam();
    await confirmClose();
    await waitFor(() => expect(adminApi.closeTeam).toHaveBeenCalledOnce());

    act(() =>
      view.store.dispatch(
        accountUpdated({ account: { ...admin, id: 8, email: 'other@example.test' }, sessionEpoch: getAuthSessionEpoch() }),
      ),
    );
    await waitFor(() => expect(screen.queryByRole('heading', { level: 2, name: 'Orbit' })).toBeNull());
    await act(async () => {
      pending.resolve(closedTeam);
      await pending.promise;
    });

    expect(screen.queryByText('Team closed.')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
    expect(adminApi.closeTeam).toHaveBeenCalledOnce();
  });

  it('renders no administration action for a non-admin account', async () => {
    const student: AccountDTO = { ...admin, role: 'STUDENT' };
    setup(student);

    expect(await screen.findByText('You do not have access to this page.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Close team' })).toBeNull();
    expect(adminApi.teams).not.toHaveBeenCalled();
  });
});
