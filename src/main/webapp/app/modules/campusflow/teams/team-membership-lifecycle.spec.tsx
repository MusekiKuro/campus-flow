import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes } from 'react-router';
import type { AccountDTO, TeamDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale from 'app/shared/reducers/locale';
import { teamApi } from './team-api';
import { TeamDetail } from './team-detail';

const leader: AccountDTO = {
  id: 11,
  firstName: 'Alex',
  lastName: 'Leader',
  email: 'alex@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const member: AccountDTO = {
  id: 12,
  firstName: 'Casey',
  lastName: 'Student',
  email: 'casey@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const team: TeamDTO = {
  id: 3,
  name: 'Math',
  description: 'Research',
  leaderId: 11,
  memberCount: 2,
  version: 4,
  createdAt: '2026-10-10T08:00:00Z',
};
const roster: TeamMemberDTO[] = [
  {
    id: 31,
    teamId: 3,
    user: { id: 11, firstName: 'Alex', lastName: 'Leader' },
    role: 'LEADER',
    joinedAt: '2026-10-10T08:00:00Z',
    version: 1,
  },
  {
    id: 32,
    teamId: 3,
    user: { id: 12, firstName: 'Casey', lastName: 'Student' },
    role: 'MEMBER',
    joinedAt: '2026-10-11T08:00:00Z',
    version: 1,
  },
];

const setup = (account: AccountDTO = member) => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
  const view = render(
    <Provider store={store}>
      <MemoryRouter initialEntries={['/teams/3']}>
        <Routes>
          <Route path="/teams/:id" element={<TeamDetail />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
  return { ...view, store };
};

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((resolvePromise, rejectPromise) => {
    resolve = resolvePromise;
    reject = rejectPromise;
  });
  return { promise, resolve, reject };
};

const prepareTeamReads = () => {
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
};

afterEach(() => vi.restoreAllMocks());

describe('team membership lifecycle UI', () => {
  it('requires confirmation before a member leaves and clears the protected team view after success', async () => {
    prepareTeamReads();
    const remove = vi.spyOn(teamApi, 'removeMember').mockResolvedValue();
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    expect(remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    await waitFor(() => expect(remove).toHaveBeenCalledWith(3, 12, 4));
    expect(await screen.findByText('You left the team. Current team and project access has ended.')).toBeTruthy();
    expect(screen.queryByText('Research')).toBeNull();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('lets the leader remove a member after confirmation but offers no self-leave action', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    const members = vi.spyOn(teamApi, 'members').mockResolvedValueOnce(roster).mockResolvedValueOnce([roster[0]]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const remove = vi.spyOn(teamApi, 'removeMember').mockResolvedValue();
    setup(leader);

    expect(await screen.findByText('Transfer leadership before leaving the team.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Leave team' })).toBeNull();
    fireEvent.click(await screen.findByRole('button', { name: 'Remove from team' }));
    expect(remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    await waitFor(() => expect(remove).toHaveBeenCalledWith(3, 12, 4));
    expect(screen.getByText('Transfer leadership before leaving the team.')).toBeTruthy();
    await waitFor(() => expect(members).toHaveBeenCalledTimes(2));
    expect(screen.queryByText('Casey Student')).toBeNull();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('explains the task blocker returned by the server without claiming membership changed', async () => {
    prepareTeamReads();
    const remove = vi.spyOn(teamApi, 'removeMember').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'state.conflict' } },
    });
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    expect(
      await screen.findByText(/Check affected projects for unfinished assigned tasks or a submitted\/in-review project/i),
    ).toBeTruthy();
    expect(screen.getByText('Casey Student')).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('checks an unknown leave result by reading current teams and never repeats the DELETE', async () => {
    prepareTeamReads();
    const remove = vi.spyOn(teamApi, 'removeMember').mockRejectedValue(new Error('response lost'));
    vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    expect(await screen.findByText('You left the team. Current team and project access has ended.')).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();
    expect(teamApi.myTeams).toHaveBeenCalled();
  });

  it('blocks another membership change until a successful readback refreshes the team version', async () => {
    const detail = vi
      .spyOn(teamApi, 'detail')
      .mockResolvedValueOnce(team)
      .mockRejectedValueOnce(new Error('readback unavailable'))
      .mockResolvedValue({ ...team, version: 5 });
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const remove = vi.spyOn(teamApi, 'removeMember').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'version.conflict' } },
    });
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));
    await waitFor(() => expect(remove).toHaveBeenCalledOnce());
    expect((screen.getByRole('button', { name: 'Leave team' }) as HTMLButtonElement).disabled).toBe(true);

    fireEvent.click(await screen.findByRole('button', { name: 'Check current team membership' }));
    await waitFor(() => expect(detail).toHaveBeenCalledTimes(2));
    expect((screen.getByRole('button', { name: 'Check current team membership' }) as HTMLButtonElement).disabled).toBe(false);
    expect(remove).toHaveBeenCalledOnce();

    fireEvent.click(screen.getByRole('button', { name: 'Check current team membership' }));
    await waitFor(() => expect(detail).toHaveBeenCalledTimes(3));
    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    await waitFor(() => expect(remove).toHaveBeenCalledTimes(2));
    expect(remove).toHaveBeenNthCalledWith(2, 3, 12, 5);
  });

  it('ignores a delayed DELETE result after the authenticated session changes', async () => {
    const pendingDelete = deferred<void>();
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const remove = vi.spyOn(teamApi, 'removeMember').mockReturnValue(pendingDelete.promise);
    const view = setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));
    await waitFor(() => expect(remove).toHaveBeenCalledOnce());

    advanceAuthSessionEpoch();
    act(() => view.store.dispatch(accountUpdated({ account: member, sessionEpoch: getAuthSessionEpoch() })));
    pendingDelete.resolve(undefined);

    await waitFor(() => expect(screen.getByText('Research')).toBeTruthy());
    expect(screen.queryByText('You left the team. Current team and project access has ended.')).toBeNull();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('does not apply a delayed membership readback to the next account', async () => {
    const pendingTeams = deferred<TeamDTO[]>();
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const remove = vi.spyOn(teamApi, 'removeMember').mockRejectedValue(new Error('response lost'));
    vi.spyOn(teamApi, 'myTeams').mockReturnValue(pendingTeams.promise);
    const view = setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave team' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));
    await waitFor(() => expect(teamApi.myTeams).toHaveBeenCalledOnce());

    const anotherAccount = { ...member, id: 13, firstName: 'Dani', lastName: 'Student' };
    act(() => view.store.dispatch(accountUpdated({ account: anotherAccount, sessionEpoch: getAuthSessionEpoch() })));
    pendingTeams.resolve([]);

    await waitFor(() => expect(screen.getByText('Research')).toBeTruthy());
    expect(screen.queryByText('You left the team. Current team and project access has ended.')).toBeNull();
    expect(remove).toHaveBeenCalledOnce();
  });
});
