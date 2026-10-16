import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { configureStore } from '@reduxjs/toolkit';
import { Storage } from 'react-jhipster';
import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { bindActionCreators } from 'redux';

import setupAxiosInterceptors from './axios-interceptor';
import { campusApi } from 'app/modules/campusflow/shared/api-client';
import { draftState } from 'app/modules/campusflow/shared/draft-state';
import authentication, { clearAuthToken, clearAuthentication, initialState, login, logout } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import type { AccountDTO } from 'app/shared/api/campusflow';

const accountA: AccountDTO = {
  id: 11,
  firstName: 'Әлия',
  lastName: 'А',
  email: 'a@example.test',
  role: 'STUDENT',
  preferredLocale: 'kk',
  enabled: true,
  version: 1,
};

const accountB: AccountDTO = {
  id: 22,
  firstName: 'Бек',
  lastName: 'Б',
  email: 'b@example.test',
  role: 'STUDENT',
  preferredLocale: 'kk',
  enabled: true,
  version: 2,
};

const makeAuthenticatedStore = (account: AccountDTO) =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'kk', loadedKeys: ['kk'], lastChange: 0 },
    },
  });

const unauthorizedError = (config: InternalAxiosRequestConfig) =>
  new AxiosError('Unauthorized', AxiosError.ERR_BAD_REQUEST, config, undefined, {
    config,
    status: 401,
    statusText: 'Unauthorized',
    headers: config.headers,
    data: {},
  });

const installAppSessionInterceptor = (state: ReturnType<typeof makeAuthenticatedStore>) => {
  const actions = bindActionCreators({ clearAuthentication }, state.dispatch);
  axios.interceptors.request.clear();
  axios.interceptors.response.clear();
  setupAxiosInterceptors(() => actions.clearAuthentication('login.error.unauthorized'));
};

describe('Axios Interceptor', () => {
  const onUnauthenticated = vi.fn();

  beforeEach(() => {
    axios.interceptors.request.clear();
    axios.interceptors.response.clear();
    clearAuthToken();
    draftState.clear();
    onUnauthenticated.mockClear();
    setupAxiosInterceptors(onUnauthenticated);
  });

  afterEach(() => {
    axios.interceptors.request.clear();
    axios.interceptors.response.clear();
    clearAuthToken();
    draftState.clear();
    vi.restoreAllMocks();
  });

  it('adds the current token to requests and passes successful responses through', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    let requestAuthorization: unknown;
    const response = await axios.get('/api/account', {
      adapter(config) {
        requestAuthorization = config.headers.get('Authorization');
        return Promise.resolve({ config, data: { ok: true }, headers: {}, status: 200, statusText: 'OK' });
      },
    });

    expect(requestAuthorization).toBe('Bearer jwt-test');
    expect(response.data).toEqual({ ok: true });
    expect(onUnauthenticated).not.toHaveBeenCalled();
  });

  it('does not report a session expiry for expected login or logout rejections', async () => {
    const rejected = (url: string) =>
      axios.get(url, {
        adapter(config) {
          return Promise.reject(unauthorizedError(config));
        },
      });
    await expect(rejected('api/auth/login')).rejects.toMatchObject({ response: { status: 401 } });
    await expect(rejected('api/auth/logout')).rejects.toMatchObject({ response: { status: 401 } });
    expect(onUnauthenticated).not.toHaveBeenCalled();
  });

  it('ignores a delayed 401 from A after logout and login B', async () => {
    const state = makeAuthenticatedStore(accountA);
    installAppSessionInterceptor(state);

    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-A');
    draftState.activate(accountA.id);
    draftState.set(accountA.id, 'profile', 'self', { firstName: 'Private A' });

    let rejectA!: (error: unknown) => void;
    let requestConfigA!: InternalAxiosRequestConfig;
    let markAdapterStarted!: () => void;
    const adapterStarted = new Promise<void>(resolve => {
      markAdapterStarted = resolve;
    });
    const requestA = axios.get('/api/account', {
      adapter(config) {
        requestConfigA = config;
        markAdapterStarted();
        return new Promise<never>((_, reject) => {
          rejectA = reject;
        });
      },
    });
    await adapterStarted;
    expect(requestConfigA.headers.get('Authorization')).toBe('Bearer jwt-A');

    vi.spyOn(campusApi, 'logout').mockResolvedValue(undefined);
    expect(await state.dispatch(logout())).toBe(true);
    vi.spyOn(campusApi, 'login').mockResolvedValue({ token: 'jwt-B', expiresAt: '2026-10-10T08:00:00Z' });
    vi.spyOn(axios, 'get').mockResolvedValue({ data: accountB } as any);
    expect(await state.dispatch(login('b@example.test', 'password'))).toBe('authenticated');
    draftState.set(accountB.id, 'profile', 'self', { firstName: 'Private B' });

    rejectA(unauthorizedError(requestConfigA));
    await expect(requestA).rejects.toMatchObject({ response: { status: 401 } });
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBe('jwt-B');
    expect(state.getState().authentication).toMatchObject({ isAuthenticated: true, account: accountB });
    expect(draftState.get(accountB.id, 'profile', 'self')).toEqual({ firstName: 'Private B' });
  });

  it('clears the current session and its private data for a current 401', async () => {
    const state = makeAuthenticatedStore(accountB);
    installAppSessionInterceptor(state);
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-B');
    draftState.activate(accountB.id);
    draftState.set(accountB.id, 'profile', 'self', { firstName: 'Private B' });

    const current401 = axios.get('/api/account', {
      adapter(config) {
        return Promise.reject(unauthorizedError(config));
      },
    });
    await expect(current401).rejects.toMatchObject({ response: { status: 401 } });
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(state.getState().authentication).toMatchObject({
      isAuthenticated: false,
      account: {},
      redirectMessage: 'login.error.unauthorized',
    });
    expect(draftState.get(accountB.id, 'profile', 'self')).toBeUndefined();
  });
});
