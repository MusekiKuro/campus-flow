import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Storage } from 'react-jhipster';
import { configureStore } from '@reduxjs/toolkit';
import axios from 'axios';
import authentication, { clearAuthToken, getAccount, getAuthSessionEpoch, getSession, login, logout } from './authentication';
import locale from './locale';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import { draftState } from 'app/modules/campusflow/shared/draft-state';
import { campusApi } from 'app/modules/campusflow/shared/api-client';

const account = {
  id: 7,
  firstName: 'Әлия',
  lastName: 'Нұр',
  email: 'user@example.test',
  role: 'STUDENT',
  preferredLocale: 'kk',
  enabled: true,
  version: 1,
};
const store = () => configureStore({ reducer: { authentication, locale } });

describe('canonical session flow', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    clearAuthToken();
  });

  it('stores only the canonical JSON token in session storage', async () => {
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: { token: 'jwt-test', expiresAt: '2026-10-09T08:00:00Z' } });
    vi.spyOn(axios, 'get').mockResolvedValue({ data: account });
    const result = await store().dispatch(login('user@example.test', '  secret  '));
    expect(result).toBe('authenticated');
    expect(post).toHaveBeenCalledWith('api/auth/login', { email: 'user@example.test', password: '  secret  ' });
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBe('jwt-test');
    expect(Storage.local.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
  });

  it('revokes current session before clearing the browser token', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    draftState.activate(account.id);
    draftState.set(account.id, 'profile', 'self', { firstName: 'Private draft' });
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ status: 204 });
    const result = await store().dispatch(logout());
    expect(result).toBe(true);
    expect(post).toHaveBeenCalledWith('api/auth/logout');
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
  });

  it('reports unknown server logout while clearing local credentials', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    vi.spyOn(axios, 'post').mockRejectedValue(new Error('offline'));
    expect(await store().dispatch(logout())).toBe(false);
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
  });

  it('accepts enabled canonical AccountDTO', () => {
    const sessionEpoch = getAuthSessionEpoch();
    const pending = authentication(undefined, getAccount.pending('request', sessionEpoch));
    const next = authentication(pending, getAccount.fulfilled(account, 'request', sessionEpoch));
    expect(next.isAuthenticated).toBe(true);
    expect(next.account).toEqual(account);
  });

  it('clears a disabled session and its protected profile draft', async () => {
    const state = store();
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'disabled-session');
    draftState.activate(account.id);
    draftState.set(account.id, 'profile', 'self', { firstName: 'Private draft' });
    vi.spyOn(axios, 'get').mockResolvedValue({ data: { ...account, enabled: false } });

    expect(await state.dispatch(getSession())).toBe(false);
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(state.getState().authentication.account).toEqual({});
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
  });

  it('ignores an account read that resolves after logout', async () => {
    const state = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...authentication(undefined, { type: '' }), isAuthenticated: true, sessionHasBeenFetched: true, account },
        locale: { currentLocale: 'kk', loadedKeys: [], lastChange: 0 },
      },
    });
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    draftState.activate(account.id);
    draftState.set(account.id, 'profile', 'self', { firstName: 'Private draft' });
    let resolveRead!: (value: { data: typeof account }) => void;
    const pendingRead = new Promise<{ data: typeof account }>(resolve => {
      resolveRead = resolve;
    });
    vi.spyOn(axios, 'get').mockReturnValue(pendingRead as any);
    vi.spyOn(campusApi, 'logout').mockResolvedValue(undefined);

    const request = state.dispatch(getAccount(getAuthSessionEpoch()));
    await state.dispatch(logout());
    resolveRead({ data: account });
    await request;

    expect(state.getState().authentication.isAuthenticated).toBe(false);
    expect(state.getState().authentication.account).toEqual({});
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
  });
});
