import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes } from 'react-router';
import type { AccountDTO, MembershipRequestDTO, TeamCardDTO, TeamDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { teamApi } from './team-api';
import { TeamList } from './team-list';
import { TeamCatalog } from './team-catalog';
import { TeamDetail } from './team-detail';

const account: AccountDTO = {
  id: 11,
  firstName: 'A',
  lastName: 'B',
  email: 'a@example.test',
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
  memberCount: 1,
  version: 2,
  createdAt: '2026-10-10T08:00:00Z',
};
const card: TeamCardDTO = {
  teamId: 7,
  name: 'Physics',
  memberNames: ['N A'],
  memberCount: 1,
  categoryNames: ['Science'],
  mentorNames: [],
  teamActivity: 'ACTIVE',
};
const request: MembershipRequestDTO = {
  id: 8,
  teamId: 3,
  student: { id: 12, firstName: 'N', lastName: 'A' },
  initiator: { id: 12, firstName: 'N', lastName: 'A' },
  kind: 'JOIN_REQUEST',
  status: 'PENDING',
  createdAt: '2026-10-10T08:00:00Z',
  version: 1,
};
const renderRoute = (path: string) =>
  render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
          locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
        },
      })}
    >
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/teams" element={<TeamList />} />
          <Route path="/teams/find" element={<TeamCatalog />} />
          <Route path="/teams/:id" element={<TeamDetail />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );

beforeEach(() => vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]));
afterEach(() => vi.restoreAllMocks());

describe('team workspace', () => {
  it('saves a team edit with the current version', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const update = vi.spyOn(teamApi, 'update').mockResolvedValue({ ...team, name: 'Updated team', version: 3 });
    renderRoute('/teams/3');
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
    fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Updated team' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(update).toHaveBeenCalledWith(3, { name: 'Updated team', description: 'Research', expectedVersion: 2 }));
    expect(await screen.findByText('Updated team')).toBeTruthy();
  });

  it('rejects a pending join request with its current version', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValueOnce([request]).mockResolvedValueOnce([]);
    const decide = vi.spyOn(teamApi, 'decide').mockResolvedValue({ ...request, status: 'REJECTED', version: 2 });
    renderRoute('/teams/3');
    fireEvent.click(await screen.findByRole('button', { name: 'Reject' }));
    await waitFor(() => expect(decide).toHaveBeenCalledWith(8, { decision: 'REJECT', expectedVersion: 1 }));
  });

  it('sends an invitation after checking request history and refreshes the team', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([]);
    const invite = vi.spyOn(teamApi, 'invite').mockResolvedValue({ ...request, kind: 'INVITATION' });
    renderRoute('/teams/3');
    fireEvent.change(await screen.findByLabelText('Student user ID'), { target: { value: '12' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send invitation' }));
    await waitFor(() => expect(invite).toHaveBeenCalledWith(3, { userId: 12 }));
    await waitFor(() => expect((screen.getByLabelText('Student user ID') as HTMLInputElement).value).toBe(''));
  });

  it('does not send an invitation if request history cannot be checked', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requestHistory').mockRejectedValue(new Error('offline'));
    const invite = vi.spyOn(teamApi, 'invite');
    renderRoute('/teams/3');
    fireEvent.change(await screen.findByLabelText('Student user ID'), { target: { value: '12' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send invitation' }));
    expect(await screen.findByText('Could not load data. Try again.')).toBeTruthy();
    expect(invite).not.toHaveBeenCalled();
  });

  it('confirms a team update after a lost response only when the saved values match', async () => {
    vi.spyOn(teamApi, 'detail')
      .mockResolvedValueOnce(team)
      .mockResolvedValue({ ...team, name: 'Updated team', version: 3 });
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([]);
    const update = vi.spyOn(teamApi, 'update').mockRejectedValue(new Error('offline'));
    renderRoute('/teams/3');
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
    fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Updated team' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(update).toHaveBeenCalledOnce());
    expect(await screen.findByText('Updated team')).toBeTruthy();
    expect(screen.queryByLabelText('Team name')).toBeNull();
    expect(update).toHaveBeenCalledOnce();
  });

  it('keeps an invitation unresolved if the history refresh fails', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requestHistory').mockResolvedValueOnce([]).mockRejectedValue(new Error('offline'));
    const invite = vi.spyOn(teamApi, 'invite').mockRejectedValue(new Error('connection lost'));
    renderRoute('/teams/3');
    fireEvent.change(await screen.findByLabelText('Student user ID'), { target: { value: '12' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send invitation' }));
    expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
    expect(invite).toHaveBeenCalledOnce();
  });

  it('reloads team details after an update conflict without repeating the write', async () => {
    vi.spyOn(teamApi, 'detail')
      .mockResolvedValueOnce(team)
      .mockResolvedValue({ ...team, name: 'Server team', version: 3 });
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const update = vi.spyOn(teamApi, 'update').mockRejectedValue({ isAxiosError: true, response: { status: 409 } });
    renderRoute('/teams/3');
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
    fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Local name' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(update).toHaveBeenCalledOnce());
    expect(await screen.findByText('Server team')).toBeTruthy();
    expect(update).toHaveBeenCalledOnce();
  });
  it('keeps an uncertain create blocked after refreshed teams include a matching entry', async () => {
    const list = vi
      .spyOn(teamApi, 'myTeams')
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([team]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    const create = vi.spyOn(teamApi, 'create').mockRejectedValue(new Error('offline'));
    const detail = vi.spyOn(teamApi, 'detail');
    renderRoute('/teams');
    fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: 'Math' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Research' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    expect(create).toHaveBeenCalledTimes(1);
    expect((screen.getByRole('button', { name: 'Create team' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe('Math');
    fireEvent.click(screen.getByRole('button', { name: 'Reload current data' }));
    expect(await screen.findByText('Math')).toBeTruthy();
    expect(screen.getByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
    expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe('Math');
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('Research');
    expect((screen.getByRole('button', { name: 'Create team' }) as HTMLButtonElement).disabled).toBe(true);
    expect(create).toHaveBeenCalledTimes(1);
    expect(detail).not.toHaveBeenCalled();
  });

  it('renders only public card fields and reconciles an uncertain join before another write', async () => {
    vi.spyOn(teamApi, 'catalog').mockResolvedValue({ content: [card], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    vi.spyOn(teamApi, 'requests')
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([{ ...request, teamId: 7, student: { id: 11, firstName: 'A', lastName: 'B' } }]);
    const history = vi
      .spyOn(teamApi, 'requestHistory')
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([{ ...request, teamId: 7, student: { id: 11, firstName: 'A', lastName: 'B' } }]);
    const join = vi.spyOn(teamApi, 'join').mockRejectedValue(new Error('offline'));
    renderRoute('/teams/find');
    expect(await screen.findByText('Physics')).toBeTruthy();
    expect(screen.getByText('Science')).toBeTruthy();
    expect(screen.queryByText('Research')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Request to join' }));
    await waitFor(() => expect(history).toHaveBeenCalledTimes(2));
    expect(join).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Pending request')).toBeTruthy();
  });

  it('lets the actual leader accept a versioned join request and reloads members', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
    const members = vi
      .spyOn(teamApi, 'members')
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([{ id: 30, teamId: 3, user: request.student, role: 'MEMBER', joinedAt: '2026-10-10T08:00:00Z', version: 1 }]);
    vi.spyOn(teamApi, 'requests')
      .mockResolvedValueOnce([request])
      .mockResolvedValueOnce([{ ...request, status: 'ACCEPTED', version: 2 }]);
    const decide = vi.spyOn(teamApi, 'decide').mockResolvedValue({ ...request, status: 'ACCEPTED', version: 2 });
    renderRoute('/teams/3');
    fireEvent.click(await screen.findByRole('button', { name: 'Accept' }));
    await waitFor(() => expect(decide).toHaveBeenCalledWith(8, { decision: 'ACCEPT', expectedVersion: 1 }));
    await waitFor(() => expect(members).toHaveBeenCalledTimes(2));
  });

  it('does not show an empty invitation state when loading teams failed', async () => {
    vi.spyOn(teamApi, 'requests').mockRejectedValue(new Error('offline'));
    renderRoute('/teams');
    expect(await screen.findByText('Could not load data. Try again.')).toBeTruthy();
    expect(screen.queryByText('No pending invitations.')).toBeNull();
  });

  it('reconciles an uncertain cancellation from request history without posting again', async () => {
    vi.spyOn(teamApi, 'catalog').mockResolvedValue({ content: [card], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    const joined = { ...request, teamId: 7, student: { id: 11, firstName: 'A', lastName: 'B' } };
    vi.spyOn(teamApi, 'requests').mockResolvedValue([joined]);
    vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([{ ...joined, status: 'CANCELLED', version: 2 }]);
    const cancel = vi.spyOn(teamApi, 'cancel').mockRejectedValue(new Error('offline'));
    renderRoute('/teams/find');
    fireEvent.click(await screen.findByRole('button', { name: 'Cancel request' }));
    await waitFor(() => expect(cancel).toHaveBeenCalledTimes(1));
    expect(await screen.findByRole('button', { name: 'Request to join' })).toBeTruthy();
    expect(cancel).toHaveBeenCalledTimes(1);
  });

  it('allows the invitation recipient to reject with the current version and removes the pending row', async () => {
    const invitation: MembershipRequestDTO = {
      ...request,
      teamId: 7,
      kind: 'INVITATION',
      student: { id: 11, firstName: 'A', lastName: 'B' },
      initiator: { id: 20, firstName: 'L', lastName: 'M' },
    };
    vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValueOnce([invitation]).mockResolvedValueOnce([]);
    const decide = vi.spyOn(teamApi, 'decide').mockResolvedValue({ ...invitation, status: 'REJECTED', version: 2 });
    renderRoute('/teams');
    fireEvent.click(await screen.findByRole('button', { name: 'Reject' }));
    await waitFor(() => expect(decide).toHaveBeenCalledWith(8, { decision: 'REJECT', expectedVersion: 1 }));
    expect(await screen.findByText('No pending invitations.')).toBeTruthy();
  });

  it('does not offer join for a team already in the current student membership list', async () => {
    vi.spyOn(teamApi, 'catalog').mockResolvedValue({ content: [card], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    vi.spyOn(teamApi, 'myTeams').mockResolvedValue([{ ...team, id: 7, name: 'Physics' }]);
    renderRoute('/teams/find');
    expect(await screen.findByText('Physics')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Request to join' })).toBeNull();
  });

  it('compares an uncertain team update with the submitted values while preserving later edits', async () => {
    vi.spyOn(teamApi, 'detail')
      .mockResolvedValueOnce(team)
      .mockResolvedValueOnce({ ...team, name: 'Third name', version: 3 });
    vi.spyOn(teamApi, 'members').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
    vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([]);
    let rejectWrite!: (error: Error) => void;
    const update = vi.spyOn(teamApi, 'update').mockImplementation(
      () =>
        new Promise((_resolve, reject) => {
          rejectWrite = reject;
        }),
    );
    renderRoute('/teams/3');
    fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
    fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Second name' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(update).toHaveBeenCalledWith(3, { name: 'Second name', description: 'Research', expectedVersion: 2 }));
    fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Third name' } });
    rejectWrite(new Error('offline'));
    expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
    expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe('Third name');
  });
});
