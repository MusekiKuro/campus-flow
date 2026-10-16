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
const successor: AccountDTO = {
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
  leaderId: leader.id,
  memberCount: 2,
  version: 4,
  createdAt: '2026-10-10T08:00:00Z',
};
const roster: TeamMemberDTO[] = [
  {
    id: 31,
    teamId: 3,
    user: { id: leader.id, firstName: leader.firstName, lastName: leader.lastName },
    role: 'LEADER',
    joinedAt: '2026-10-10T08:00:00Z',
    version: 1,
  },
  {
    id: 32,
    teamId: 3,
    user: { id: successor.id, firstName: successor.firstName, lastName: successor.lastName },
    role: 'MEMBER',
    joinedAt: '2026-10-11T08:00:00Z',
    version: 1,
  },
];
const transferredTeam: TeamDTO = { ...team, leaderId: successor.id, version: 5 };
const transferredRoster: TeamMemberDTO[] = [
  { ...roster[0], id: 33, role: 'MEMBER' },
  { ...roster[1], id: 34, role: 'LEADER' },
];
const conflict = (code: string) => Object.assign(new Error('Conflict'), { isAxiosError: true, response: { status: 409, data: { code } } });

const setup = (account: AccountDTO = leader) => {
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

const prepareReads = () => {
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
};

const chooseSuccessor = async () => {
  fireEvent.change(await screen.findByLabelText('Next team leader'), { target: { value: String(successor.id) } });
};

const click = async (element: Element) =>
  act(async () => {
    fireEvent.click(element);
    await Promise.resolve();
  });

const confirmTransfer = async () => {
  await click(await screen.findByRole('button', { name: 'Choose successor' }));
  await click(await screen.findByRole('button', { name: 'Confirm transfer' }));
};

afterEach(() => vi.restoreAllMocks());

describe('team leadership transfer UI', () => {
  it('offers only active roster members to the current student leader', async () => {
    prepareReads();
    setup();

    const select = (await screen.findByLabelText('Next team leader')) as HTMLSelectElement;
    expect(Array.from(select.options).map(option => option.value)).toEqual(['', String(successor.id)]);
    expect(screen.getByRole('button', { name: 'Choose successor' })).toBeTruthy();
  });

  it('offers no leadership transfer action to a team member who is not the leader', async () => {
    prepareReads();
    const transfer = vi.spyOn(teamApi, 'transferLeadership');
    setup(successor);

    expect(await screen.findByRole('heading', { level: 1, name: 'Math' })).toBeTruthy();
    expect(screen.queryByLabelText('Next team leader')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Choose successor' })).toBeNull();
    expect(transfer).not.toHaveBeenCalled();
  });

  it('requires confirmation, honors cancel, and refreshes team, roster, and requests after success', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValueOnce(team).mockResolvedValueOnce(transferredTeam);
    const members = vi.spyOn(teamApi, 'members').mockResolvedValueOnce(roster).mockResolvedValueOnce(transferredRoster);
    const requests = vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const transfer = vi.spyOn(teamApi, 'transferLeadership').mockResolvedValue(transferredTeam);
    setup();
    await chooseSuccessor();

    await click(screen.getByRole('button', { name: 'Choose successor' }));
    expect(screen.getByText(/You will remain a team member/)).toBeTruthy();
    expect(transfer).not.toHaveBeenCalled();
    await click(screen.getByRole('button', { name: 'Cancel transfer' }));
    expect(transfer).not.toHaveBeenCalled();

    await chooseSuccessor();
    await confirmTransfer();

    expect(await screen.findByText(/Leadership was transferred to Casey Student/)).toBeTruthy();
    expect(transfer).toHaveBeenCalledOnce();
    expect(transfer).toHaveBeenCalledWith(3, successor.id, team.version);
    await waitFor(() => expect(members).toHaveBeenCalledTimes(2));
    expect(teamApi.detail).toHaveBeenCalledTimes(2);
    expect(requests).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole('button', { name: 'Choose successor' })).toBeNull();
    expect(screen.getByText('Casey Student')).toBeTruthy();
    expect(screen.getByText('Alex Leader')).toBeTruthy();
  });

  it('preserves the selected member on a 409 and requires fresh reads plus a new confirmation', async () => {
    const freshTeam = { ...team, version: 6 };
    vi.spyOn(teamApi, 'detail').mockResolvedValueOnce(team).mockResolvedValueOnce(freshTeam).mockResolvedValueOnce(transferredTeam);
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const transfer = vi
      .spyOn(teamApi, 'transferLeadership')
      .mockRejectedValueOnce(conflict('state.conflict'))
      .mockResolvedValue(transferredTeam);
    setup();
    await chooseSuccessor();
    await confirmTransfer();

    expect(await screen.findByText(/project is submitted or under review/i)).toBeTruthy();
    expect((screen.getByLabelText('Next team leader') as HTMLSelectElement).value).toBe(String(successor.id));
    expect(transfer).toHaveBeenCalledOnce();
    expect(teamApi.detail).toHaveBeenCalledTimes(1);
    await click(screen.getByRole('button', { name: 'Check current team' }));
    await waitFor(() => expect(teamApi.detail).toHaveBeenCalledTimes(2));
    expect(transfer).toHaveBeenCalledOnce();

    await chooseSuccessor();
    await confirmTransfer();
    await waitFor(() => expect(transfer).toHaveBeenCalledTimes(2));
    expect(transfer).toHaveBeenLastCalledWith(3, successor.id, freshTeam.version);
  });

  it('reads back a lost successful response and never resubmits the transfer', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValueOnce(team).mockResolvedValueOnce(transferredTeam);
    vi.spyOn(teamApi, 'members').mockResolvedValueOnce(roster).mockResolvedValueOnce(transferredRoster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const transfer = vi.spyOn(teamApi, 'transferLeadership').mockRejectedValue(new Error('response lost'));
    setup();
    await chooseSuccessor();
    await confirmTransfer();

    expect(await screen.findByText(/Leadership was transferred to Casey Student/)).toBeTruthy();
    expect(transfer).toHaveBeenCalledOnce();
    expect(teamApi.detail).toHaveBeenCalledTimes(2);
  });

  it('keeps an unknown transfer locked when readback fails and does not create a ghost retry', async () => {
    vi.spyOn(teamApi, 'detail')
      .mockResolvedValueOnce(team)
      .mockRejectedValueOnce(new Error('readback unavailable'))
      .mockResolvedValueOnce({ ...team, version: 6 });
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const transfer = vi.spyOn(teamApi, 'transferLeadership').mockRejectedValue(new Error('response lost'));
    setup();
    await chooseSuccessor();
    await confirmTransfer();

    expect(await screen.findByText(/transfer result is unknown/i)).toBeTruthy();
    expect(transfer).toHaveBeenCalledOnce();
    expect(screen.queryByRole('button', { name: 'Transfer leadership' })).toBeNull();
    await click(screen.getByRole('button', { name: 'Check current team' }));
    await waitFor(() => expect(teamApi.detail).toHaveBeenCalledTimes(3));
    expect(transfer).toHaveBeenCalledOnce();
    expect((screen.getByLabelText('Next team leader') as HTMLSelectElement).value).toBe(String(successor.id));
  });

  it('does not apply a delayed transfer result after switching accounts', async () => {
    const pending = deferred<TeamDTO>();
    prepareReads();
    const transfer = vi.spyOn(teamApi, 'transferLeadership').mockReturnValue(pending.promise);
    const view = setup();
    await chooseSuccessor();
    await confirmTransfer();
    await waitFor(() => expect(transfer).toHaveBeenCalledOnce());

    act(() => view.store.dispatch(accountUpdated({ account: { ...successor }, sessionEpoch: getAuthSessionEpoch() })));
    await screen.findByRole('heading', { level: 1, name: 'Math' });
    await act(async () => {
      pending.resolve(transferredTeam);
      await pending.promise;
    });

    expect(screen.queryByText(/Leadership was transferred to Casey Student/)).toBeNull();
    expect(screen.queryByRole('button', { name: 'Choose successor' })).toBeNull();
    expect(transfer).toHaveBeenCalledOnce();
  });

  it('clears the protected transfer draft and ignores a delayed result after same-account session rotation', async () => {
    const pending = deferred<TeamDTO>();
    vi.spyOn(teamApi, 'detail').mockResolvedValueOnce(team).mockResolvedValue(transferredTeam);
    vi.spyOn(teamApi, 'members').mockResolvedValueOnce(roster).mockResolvedValue(transferredRoster);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const transfer = vi.spyOn(teamApi, 'transferLeadership').mockReturnValue(pending.promise);
    const view = setup();
    await chooseSuccessor();
    await confirmTransfer();
    await waitFor(() => expect(transfer).toHaveBeenCalledOnce());

    advanceAuthSessionEpoch();
    act(() => view.store.dispatch(accountUpdated({ account: { ...leader }, sessionEpoch: getAuthSessionEpoch() })));
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Choose successor' })).toBeNull());
    await act(async () => {
      pending.resolve(transferredTeam);
      await pending.promise;
    });

    expect(screen.queryByText(/Leadership was transferred to Casey Student/)).toBeNull();
    expect(screen.getByText('Casey Student')).toBeTruthy();
    expect(transfer).toHaveBeenCalledOnce();
  });

  it('shows task and project access choices for the real assigned-task blocker', async () => {
    prepareReads();
    vi.spyOn(teamApi, 'transferLeadership').mockRejectedValue(conflict('membership.assignedTasks'));
    setup();
    await chooseSuccessor();
    await confirmTransfer();

    expect(await screen.findByText(/add yourself as a project member or manually reassign those tasks/i)).toBeTruthy();
    expect(teamApi.transferLeadership).toHaveBeenCalledOnce();
  });
});
