import React from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, renderHook, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { Link, MemoryRouter, Route, Routes } from 'react-router';
import type { AccountDTO, MembershipRequestDTO, PageTeamCardDTO, TeamDTO } from 'app/shared/api/campusflow';
import authentication, { accountUpdated, clearAuthentication, initialState, logout } from 'app/shared/reducers/authentication';
import { getAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale, { updateLocale } from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { teamApi } from './team-api';
import { TeamList } from './team-list';
import { TeamCatalog } from './team-catalog';
import { TeamDetail } from './team-detail';
import { useTeamSession } from './team-session';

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
const invitation: MembershipRequestDTO = {
  id: 8,
  teamId: 3,
  student: { id: 11, firstName: 'A', lastName: 'B' },
  initiator: { id: 20, firstName: 'L', lastName: 'M' },
  kind: 'INVITATION',
  status: 'PENDING',
  createdAt: '2026-10-10T08:00:00Z',
  version: 1,
};
const card = {
  teamId: 7,
  name: 'Physics',
  memberNames: ['N A'],
  memberCount: 1,
  categoryNames: ['Science'],
  mentorNames: [],
  teamActivity: 'ACTIVE' as const,
};
const page = (category: string): PageTeamCardDTO => ({
  content: [{ ...card, categoryNames: [category] }],
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
});
const conflict = Object.assign(new Error('Conflict'), { isAxiosError: true, response: { status: 409 } });
const storeFor = (viewer = account) =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: viewer, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
const mount = (path: string, store = storeFor()) => ({
  store,
  ...render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/teams" element={<TeamList />} />
          <Route path="/teams/find" element={<TeamCatalog />} />
          <Route path="/teams/:id" element={<TeamDetail />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  ),
});
const defer = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};
afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
});

it('does not invalidate an in-flight team write when a read starts', () => {
  const { result } = renderHook(() => useTeamSession(account.id));
  const writeIsCurrent = result.current.current();
  result.current.capture();
  expect(writeIsCurrent()).toBe(true);
});

it('does not show an old team update after navigating to another team', async () => {
  const pendingUpdate = defer<TeamDTO>();
  const nextTeam = { ...team, id: 4, name: 'Biology', description: 'Lab work' };
  vi.spyOn(teamApi, 'detail').mockImplementation(id => Promise.resolve(id === team.id ? team : nextTeam));
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const update = vi.spyOn(teamApi, 'update').mockReturnValue(pendingUpdate.promise);
  render(
    <Provider store={storeFor()}>
      <MemoryRouter initialEntries={['/teams/3']}>
        <Link to="/teams/4">Switch team</Link>
        <Routes>
          <Route path="/teams/:id" element={<TeamDetail />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
  fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
  fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Edited old team' } });
  fireEvent.click(screen.getByRole('button', { name: 'Save' }));
  await waitFor(() => expect(update).toHaveBeenCalledTimes(1));
  fireEvent.click(screen.getByRole('link', { name: 'Switch team' }));
  expect(await screen.findByRole('heading', { level: 1, name: 'Biology' })).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Edit' }));
  expect(screen.getByRole('button', { name: 'Save' }).hasAttribute('disabled')).toBe(false);
  await act(async () => {
    pendingUpdate.resolve({ ...team, name: 'Edited old team', version: 3 });
    await pendingUpdate.promise;
  });
  expect(screen.getByRole('heading', { level: 1, name: 'Biology' })).toBeTruthy();
  expect(screen.queryByRole('heading', { level: 1, name: 'Edited old team' })).toBeNull();
});

it('keeps the successful PUT version when an earlier locale GET finishes last', async () => {
  const pendingUpdate = defer<TeamDTO>();
  const pendingRead = defer<TeamDTO>();
  const updated = { ...team, name: 'New math', description: 'New research', version: 3 };
  const detail = vi.spyOn(teamApi, 'detail').mockResolvedValueOnce(team).mockReturnValueOnce(pendingRead.promise);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const update = vi
    .spyOn(teamApi, 'update')
    .mockReturnValueOnce(pendingUpdate.promise)
    .mockResolvedValueOnce({ ...updated, version: 4 });
  const { store } = mount('/teams/3');
  fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
  fireEvent.change(screen.getByLabelText('Team name'), { target: { value: updated.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: updated.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Save' }));
  await waitFor(() => expect(update).toHaveBeenCalledWith(3, { name: updated.name, description: updated.description, expectedVersion: 2 }));
  act(() => store.dispatch(updateLocale('ru')));
  await waitFor(() => expect(detail).toHaveBeenCalledTimes(2));
  await act(async () => {
    pendingUpdate.resolve(updated);
    await pendingUpdate.promise;
  });
  expect(screen.getByRole('heading', { level: 1, name: updated.name })).toBeTruthy();
  await act(async () => {
    pendingRead.resolve(team);
    await pendingRead.promise;
  });
  expect(screen.getByRole('heading', { level: 1, name: updated.name })).toBeTruthy();
  expect(screen.getByText(updated.description)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Редактировать' }));
  fireEvent.click(screen.getByRole('button', { name: 'Сохранить' }));
  await waitFor(() =>
    expect(update).toHaveBeenLastCalledWith(3, { name: updated.name, description: updated.description, expectedVersion: 3 }),
  );
});

it('keeps an unknown create and its draft when only an old identical team appears after a pending initial read', async () => {
  const pendingInitial = defer<TeamDTO[]>();
  const list = vi
    .spyOn(teamApi, 'myTeams')
    .mockReturnValueOnce(pendingInitial.promise)
    .mockResolvedValueOnce([team])
    .mockResolvedValueOnce([team]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const create = vi.spyOn(teamApi, 'create').mockRejectedValue(new Error('offline'));
  const detail = vi.spyOn(teamApi, 'detail');
  mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: team.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: team.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
  expect(create).toHaveBeenCalledTimes(1);
  expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
  expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe(team.name);
  expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe(team.description);
  expect((screen.getByRole('button', { name: 'Create team' }) as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(create).toHaveBeenCalledTimes(1);
  expect(detail).not.toHaveBeenCalled();
  await act(async () => {
    pendingInitial.resolve([team]);
    await pendingInitial.promise;
  });
});

it('waits for a deferred create preflight before sending exactly one POST', async () => {
  const pendingPreflight = defer<TeamDTO[]>();
  const list = vi.spyOn(teamApi, 'myTeams').mockResolvedValueOnce([]).mockReturnValueOnce(pendingPreflight.promise);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const create = vi.spyOn(teamApi, 'create').mockResolvedValue(team);
  const detail = vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  mount('/teams');
  expect(await screen.findByText('You are not in a team yet.')).toBeTruthy();
  fireEvent.change(screen.getByLabelText('Team name'), { target: { value: team.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: team.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
  expect(create).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(create).not.toHaveBeenCalled();
  await act(async () => {
    pendingPreflight.resolve([]);
    await pendingPreflight.promise;
  });
  await waitFor(() => expect(create).toHaveBeenCalledTimes(1));
  expect(create).toHaveBeenCalledWith({ name: team.name, description: team.description });
  await waitFor(() => expect(detail).toHaveBeenCalledWith(team.id));
  expect(await screen.findByRole('heading', { level: 1, name: team.name })).toBeTruthy();
});

it('keeps an unknown create after one new identical team appears after preflight', async () => {
  const newTeam = { ...team, id: 4 };
  vi.spyOn(teamApi, 'myTeams').mockResolvedValueOnce([team]).mockResolvedValueOnce([team]).mockResolvedValueOnce([team, newTeam]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const create = vi.spyOn(teamApi, 'create').mockRejectedValue(new Error('offline'));
  const detail = vi.spyOn(teamApi, 'detail');
  mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: team.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: team.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
  expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe(team.name);
  expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe(team.description);
  expect((screen.getByRole('button', { name: 'Create team' }) as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(create).toHaveBeenCalledTimes(1);
  expect(detail).not.toHaveBeenCalled();
});

it('does not claim another session’s matching team as the result of an unknown POST', async () => {
  const otherSessionTeam = { ...team, id: 4 };
  const list = vi
    .spyOn(teamApi, 'myTeams')
    .mockResolvedValueOnce([team])
    .mockResolvedValueOnce([team])
    .mockResolvedValue([team, otherSessionTeam]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  let rejectPost!: (error: Error) => void;
  const create = vi.spyOn(teamApi, 'create').mockImplementation(
    () =>
      new Promise((_resolve, reject) => {
        rejectPost = reject;
      }),
  );
  const detail = vi.spyOn(teamApi, 'detail').mockResolvedValue(otherSessionTeam);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  mount('/teams');
  expect(await screen.findByText('Math')).toBeTruthy();
  fireEvent.change(screen.getByLabelText('Team name'), { target: { value: team.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: team.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  await waitFor(() => expect(create).toHaveBeenCalledTimes(1));
  expect(list).toHaveBeenCalledTimes(2);
  await act(async () => {
    rejectPost(new Error('offline'));
    await Promise.resolve();
  });
  expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
  expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe(team.name);
  expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe(team.description);
  expect((screen.getByRole('button', { name: 'Create team' }) as HTMLButtonElement).disabled).toBe(true);
  expect(detail).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Reload current data' }));
  await waitFor(() => expect(list).toHaveBeenCalledTimes(4));
  expect(screen.getByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
  expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe(team.description);
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(create).toHaveBeenCalledTimes(1);
  expect(detail).not.toHaveBeenCalled();
});

it('keeps an uncertain create blocked when multiple new identical IDs appear', async () => {
  const second = { ...team, id: 4 };
  const third = { ...team, id: 5 };
  vi.spyOn(teamApi, 'myTeams').mockResolvedValueOnce([team]).mockResolvedValueOnce([team]).mockResolvedValueOnce([team, second, third]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const create = vi.spyOn(teamApi, 'create').mockRejectedValue(new Error('offline'));
  const detail = vi.spyOn(teamApi, 'detail');
  mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: team.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: team.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
  expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe(team.name);
  expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe(team.description);
  expect((screen.getByRole('button', { name: 'Create team' }) as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  expect(create).toHaveBeenCalledTimes(1);
  expect(detail).not.toHaveBeenCalled();
});

it('does not POST when create preflight cannot establish the baseline', async () => {
  vi.spyOn(teamApi, 'myTeams').mockRejectedValue(new Error('offline'));
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const create = vi.spyOn(teamApi, 'create');
  mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: team.name } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: team.description } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  await waitFor(() => expect(teamApi.myTeams).toHaveBeenCalledTimes(2));
  expect(create).not.toHaveBeenCalled();
  expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe(team.name);
});

it('keeps a create draft in memory for the same account after session expiry', async () => {
  draftState.activate(account.id);
  vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const first = mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: 'Draft name' } });
  act(() => first.store.dispatch(clearAuthentication('login.error.unauthorized')));
  first.unmount();
  draftState.activate(account.id);
  mount('/teams');
  expect(((await screen.findByLabelText('Team name')) as HTMLInputElement).value).toBe('Draft name');
});

it('does not reveal another account create draft and clears it on explicit logout', async () => {
  draftState.activate(account.id);
  vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const first = mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: 'Private draft' } });
  act(() => first.store.dispatch(clearAuthentication('login.error.unauthorized')));
  first.unmount();
  const other = { ...account, id: 12, email: 'other@example.test' };
  draftState.activate(other.id);
  const second = mount('/teams', storeFor(other));
  expect(((await screen.findByLabelText('Team name')) as HTMLInputElement).value).toBe('');
  second.unmount();
  draftState.activate(account.id);
  const third = mount('/teams');
  expect(((await screen.findByLabelText('Team name')) as HTMLInputElement).value).toBe('');
  await act(async () => {
    await third.store.dispatch(logout());
  });
  third.unmount();
  draftState.activate(account.id);
  mount('/teams');
  expect(((await screen.findByLabelText('Team name')) as HTMLInputElement).value).toBe('');
});

it('settles a delayed create after locale change starts another team read', async () => {
  const pendingCreate = defer<TeamDTO>();
  const list = vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  vi.spyOn(teamApi, 'create').mockReturnValue(pendingCreate.promise);
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  const { store } = mount('/teams');
  fireEvent.change(await screen.findByLabelText('Team name'), { target: { value: 'Math' } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Research' } });
  fireEvent.click(screen.getByRole('button', { name: 'Create team' }));
  await waitFor(() => expect(teamApi.create).toHaveBeenCalledTimes(1));
  act(() => store.dispatch(updateLocale('ru')));
  await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
  await act(async () => {
    pendingCreate.resolve(team);
    await pendingCreate.promise;
  });
  expect(await screen.findByRole('heading', { name: 'Math' })).toBeTruthy();
});

it('keeps edit and invite drafts for the same account after session expiry', async () => {
  draftState.activate(account.id);
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const first = mount('/teams/3');
  fireEvent.click(await screen.findByRole('button', { name: 'Edit' }));
  fireEvent.change(screen.getByLabelText('Team name'), { target: { value: 'Edited draft' } });
  fireEvent.change(screen.getByLabelText('Student user ID'), { target: { value: '42' } });
  first.unmount();
  draftState.suspend(account.id);
  draftState.activate(account.id);
  mount('/teams/3');
  expect(((await screen.findByLabelText('Student user ID')) as HTMLInputElement).value).toBe('42');
  expect((screen.getByLabelText('Team name') as HTMLInputElement).value).toBe('Edited draft');
});

it('refreshes a conflicting catalog cancellation and uses the new version on retry', async () => {
  const joinRequest = { ...invitation, kind: 'JOIN_REQUEST' as const, teamId: 7, initiator: invitation.student };
  vi.spyOn(teamApi, 'catalog').mockResolvedValue(page('Science'));
  vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([joinRequest]);
  vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([{ ...joinRequest, version: 2 }]);
  const cancel = vi
    .spyOn(teamApi, 'cancel')
    .mockRejectedValueOnce(conflict)
    .mockResolvedValueOnce({ ...joinRequest, status: 'CANCELLED', version: 3 });
  mount('/teams/find');
  fireEvent.click(await screen.findByRole('button', { name: 'Cancel request' }));
  await waitFor(() => expect(cancel).toHaveBeenCalledTimes(1));
  fireEvent.click(await screen.findByRole('button', { name: 'Cancel request' }));
  await waitFor(() => expect(cancel).toHaveBeenCalledWith(8, 2));
});

it('refreshes a conflicting invitation decision before retrying with its new version', async () => {
  vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests')
    .mockResolvedValueOnce([invitation])
    .mockResolvedValueOnce([{ ...invitation, version: 2 }])
    .mockResolvedValueOnce([]);
  vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([{ ...invitation, version: 2 }]);
  const decide = vi
    .spyOn(teamApi, 'decide')
    .mockRejectedValueOnce(conflict)
    .mockResolvedValueOnce({ ...invitation, status: 'REJECTED', version: 3 });
  mount('/teams');
  fireEvent.click(await screen.findByRole('button', { name: 'Reject' }));
  await waitFor(() => expect(teamApi.requests).toHaveBeenCalledTimes(2));
  fireEvent.click(await screen.findByRole('button', { name: 'Reject' }));
  await waitFor(() => expect(decide).toHaveBeenCalledWith(8, { decision: 'REJECT', expectedVersion: 2 }));
});

it('refreshes a conflicting leader decision before retrying with its new version', async () => {
  const joinRequest = {
    ...invitation,
    kind: 'JOIN_REQUEST' as const,
    student: { id: 12, firstName: 'N', lastName: 'A' },
    initiator: { id: 12, firstName: 'N', lastName: 'A' },
  };
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests')
    .mockResolvedValueOnce([joinRequest])
    .mockResolvedValueOnce([{ ...joinRequest, version: 2 }])
    .mockResolvedValueOnce([]);
  const decide = vi
    .spyOn(teamApi, 'decide')
    .mockRejectedValueOnce(conflict)
    .mockResolvedValueOnce({ ...joinRequest, status: 'ACCEPTED', version: 3 });
  mount('/teams/3');
  fireEvent.click(await screen.findByRole('button', { name: 'Accept' }));
  await waitFor(() => expect(teamApi.requests).toHaveBeenCalledTimes(2));
  fireEvent.click(await screen.findByRole('button', { name: 'Accept' }));
  await waitFor(() => expect(decide).toHaveBeenCalledWith(8, { decision: 'ACCEPT', expectedVersion: 2 }));
});

it('keeps the invite user ID after 409 and does not repost an existing pending invitation', async () => {
  const pendingInvite = {
    ...invitation,
    student: { id: 42, firstName: 'N', lastName: 'A' },
    initiator: { id: 11, firstName: 'A', lastName: 'B' },
  };
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValueOnce([]).mockResolvedValueOnce([pendingInvite]);
  vi.spyOn(teamApi, 'requestHistory').mockResolvedValue([]);
  const invite = vi.spyOn(teamApi, 'invite').mockRejectedValue(conflict);
  mount('/teams/3');
  fireEvent.change(await screen.findByLabelText('Student user ID'), { target: { value: '42' } });
  fireEvent.click(screen.getByRole('button', { name: 'Send invitation' }));
  await waitFor(() => expect(teamApi.requests).toHaveBeenCalledTimes(2));
  expect((screen.getByLabelText('Student user ID') as HTMLInputElement).value).toBe('42');
  fireEvent.click(screen.getByRole('button', { name: 'Send invitation' }));
  expect(invite).toHaveBeenCalledTimes(1);
});

it('reconciles an uncertain invitation that was already accepted', async () => {
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requestHistory')
    .mockResolvedValueOnce([])
    .mockResolvedValueOnce([{ ...invitation, student: { id: 42, firstName: 'N', lastName: 'A' }, status: 'ACCEPTED' }]);
  vi.spyOn(teamApi, 'invite').mockRejectedValue(new Error('offline'));
  mount('/teams/3');
  fireEvent.change(await screen.findByLabelText('Student user ID'), { target: { value: '42' } });
  fireEvent.click(screen.getByRole('button', { name: 'Send invitation' }));
  await waitFor(() => expect((screen.getByLabelText('Student user ID') as HTMLInputElement).value).toBe(''));
  expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();
});

it('releases an uncertain join when history records terminal acceptance', async () => {
  vi.spyOn(teamApi, 'catalog').mockResolvedValue(page('Science'));
  vi.spyOn(teamApi, 'myTeams')
    .mockResolvedValueOnce([])
    .mockResolvedValueOnce([{ ...team, id: 7, name: 'Physics' }]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requestHistory')
    .mockResolvedValueOnce([])
    .mockResolvedValueOnce([{ ...invitation, teamId: 7, kind: 'JOIN_REQUEST', status: 'ACCEPTED', initiator: invitation.student }]);
  vi.spyOn(teamApi, 'join').mockRejectedValue(new Error('offline'));
  mount('/teams/find');
  fireEvent.click(await screen.findByRole('button', { name: 'Request to join' }));
  expect(await screen.findByText('You are a member')).toBeTruthy();
  expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();
});

it('refreshes localized category names after the account locale is saved', async () => {
  const catalog = vi
    .spyOn(teamApi, 'catalog')
    .mockResolvedValueOnce(page('Science'))
    .mockResolvedValueOnce(page('Science'))
    .mockResolvedValueOnce(page('Ғылым'));
  vi.spyOn(teamApi, 'myTeams').mockResolvedValue([]);
  vi.spyOn(teamApi, 'requests').mockResolvedValue([]);
  const store = storeFor();
  mount('/teams/find', store);
  expect(await screen.findByText('Science')).toBeTruthy();
  act(() => store.dispatch(updateLocale('ru')));
  await waitFor(() => expect(catalog).toHaveBeenCalledTimes(2));
  act(() => store.dispatch(accountUpdated({ account: { ...account, preferredLocale: 'ru' }, sessionEpoch: getAuthSessionEpoch() })));
  await waitFor(() => expect(catalog).toHaveBeenCalledTimes(3));
  expect(await screen.findByText('Ғылым')).toBeTruthy();
});
