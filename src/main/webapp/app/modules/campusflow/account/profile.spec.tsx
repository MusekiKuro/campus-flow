import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { Storage } from 'react-jhipster';
import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { bindActionCreators } from 'redux';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import authentication, { clearAuthentication, initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { campusApi } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { Profile } from './profile';
import AppRoutes from 'app/routes';
import setupAxiosInterceptors from 'app/config/axios-interceptor';

const account = {
  id: 7,
  firstName: 'Aliya',
  lastName: 'Nur',
  email: 'user@example.test',
  role: 'STUDENT' as const,
  preferredLocale: 'en' as const,
  enabled: true,
  version: 1,
};
const anotherAccount = { ...account, id: 8, firstName: 'Dana', email: 'another@example.test' };

const unauthorizedError = (config: InternalAxiosRequestConfig) =>
  new AxiosError('Unauthorized', AxiosError.ERR_BAD_REQUEST, config, undefined, {
    config,
    status: 401,
    statusText: 'Unauthorized',
    headers: config.headers,
    data: {},
  });
const defaultAxiosAdapter = axios.defaults.adapter;
const installProfileWrite401Adapter = () => {
  let requestConfig: InternalAxiosRequestConfig | undefined;
  axios.defaults.adapter = config => {
    requestConfig = config;
    return Promise.reject(unauthorizedError(config));
  };
  return () => requestConfig;
};

const makeStore = (currentAccount = account) =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account: currentAccount },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });

type ProfileTestStore = ReturnType<typeof makeStore>;

const installAppSessionInterceptor = (store: ProfileTestStore) => {
  const actions = bindActionCreators({ clearAuthentication }, store.dispatch);
  axios.interceptors.request.clear();
  axios.interceptors.response.clear();
  setupAxiosInterceptors(() => actions.clearAuthentication('login.error.unauthorized'));
};

const renderRoutes = (store: ProfileTestStore) =>
  render(
    <Provider store={store}>
      <MemoryRouter initialEntries={['/account/profile']}>
        <AppRoutes />
      </MemoryRouter>
    </Provider>,
  );

afterEach(() => {
  axios.interceptors.request.clear();
  axios.interceptors.response.clear();
  axios.defaults.adapter = defaultAxiosAdapter;
  vi.restoreAllMocks();
  draftState.clear();
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
});

beforeEach(() => {
  Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
});

describe('CampusFlow profile component fixtures', () => {
  it('keeps a profile draft inaccessible through a current 401 and restores it after the same user confirms login', async () => {
    const store = makeStore();
    draftState.activate(account.id);
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-A');
    installAppSessionInterceptor(store);
    renderRoutes(store);

    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Edited before expiry' } });
    expect(draftState.get(account.id, 'profile', 'self')).toMatchObject({ firstName: 'Edited before expiry' });

    const getExpiredRequest = installProfileWrite401Adapter();
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(document.querySelector('.cf-profile')).toBeNull());
    const expiredRequest = getExpiredRequest();
    expect(expiredRequest?.method).toBe('put');
    expect(expiredRequest?.url).toBe('api/account');
    expect(expiredRequest?.headers.get('Authorization')).toBe('Bearer jwt-A');
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(store.getState().authentication).toMatchObject({ isAuthenticated: false, account: {} });
    expect(document.querySelector('.cf-profile')).toBeNull();
    expect(await screen.findByLabelText('Email')).toBeTruthy();
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();

    vi.spyOn(campusApi, 'login')
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 403 } })
      .mockResolvedValue({ token: 'jwt-A-again', expiresAt: '2026-10-10T08:00:00Z' });
    let resolveAccount!: (value: { data: typeof account }) => void;
    const pendingAccount = new Promise<{ data: typeof account }>(resolve => {
      resolveAccount = resolve;
    });
    const accountRead = vi
      .spyOn(axios, 'get')
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 503 } })
      .mockReturnValueOnce(pendingAccount as any);
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: account.email } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'correct horse' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    expect((await screen.findByRole('alert')).textContent).toBe('Sign-in was denied. Contact your administrator if the problem continues.');
    expect(accountRead).not.toHaveBeenCalled();
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
    expect(document.querySelector('.cf-profile')).toBeNull();

    fireEvent.change(screen.getByLabelText('Email'), { target: { value: account.email } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('The sign-in service is unavailable. Try again.'));
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
    expect(document.querySelector('.cf-profile')).toBeNull();
    expect(screen.getByLabelText('Email')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Email'), { target: { value: account.email } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    await waitFor(() => expect(accountRead).toHaveBeenCalledWith('api/account'));
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
    expect(document.querySelector('.cf-profile')).toBeNull();
    expect(screen.getByLabelText('Email')).toBeTruthy();

    resolveAccount({ data: account });
    await waitFor(() => expect(document.querySelector('.cf-profile')).not.toBeNull());
    await waitFor(() => expect(screen.getByLabelText('First name')).toHaveProperty('value', 'Edited before expiry'));
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBe('jwt-A-again');
  });

  it('preserves a suspended draft across a retry account 401 until the same user is confirmed', async () => {
    const store = makeStore();
    draftState.activate(account.id);
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-A');
    installAppSessionInterceptor(store);
    renderRoutes(store);

    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Edited before expiry' } });
    const getExpiredRequest = installProfileWrite401Adapter();
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(document.querySelector('.cf-profile')).toBeNull());
    expect(getExpiredRequest()?.headers.get('Authorization')).toBe('Bearer jwt-A');
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();

    const loginRequest = vi.spyOn(campusApi, 'login').mockResolvedValue({ token: 'jwt-A-retry', expiresAt: '2026-10-10T08:00:00Z' });
    const accountAuthorizations: string[] = [];
    let accountReads = 0;
    axios.defaults.adapter = config => {
      if (config.url !== 'api/account' || config.method?.toLowerCase() !== 'get') {
        return Promise.reject(new Error(`Unexpected retry fixture request: ${config.method} ${config.url}`));
      }
      accountAuthorizations.push(config.headers.get('Authorization') ?? '');
      accountReads += 1;
      if (accountReads === 1) return Promise.reject(unauthorizedError(config));
      return Promise.resolve({ config, data: account, headers: config.headers, status: 200, statusText: 'OK' });
    };

    fireEvent.change(await screen.findByLabelText('Email'), { target: { value: account.email } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'correct horse' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect((await screen.findByRole('alert')).textContent).toBe('The sign-in service is unavailable. Try again.');
    expect(accountAuthorizations).toEqual(['Bearer jwt-A-retry']);
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(store.getState().authentication).toMatchObject({ isAuthenticated: false, account: {} });
    expect(document.querySelector('.cf-profile')).toBeNull();
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();

    loginRequest.mockResolvedValue({ token: 'jwt-A-confirmed', expiresAt: '2026-10-10T08:00:00Z' });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    await waitFor(() => expect(screen.getByLabelText('First name')).toHaveProperty('value', 'Edited before expiry'));
    expect(accountAuthorizations).toEqual(['Bearer jwt-A-retry', 'Bearer jwt-A-confirmed']);
    expect(store.getState().authentication).toMatchObject({ isAuthenticated: true, account: { id: account.id } });
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBe('jwt-A-confirmed');
  });

  it('clears a suspended user draft when a different user confirms login', async () => {
    const store = makeStore();
    draftState.activate(account.id);
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-A');
    installAppSessionInterceptor(store);
    renderRoutes(store);
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Private A edit' } });

    const getExpiredRequest = installProfileWrite401Adapter();
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(document.querySelector('.cf-profile')).toBeNull());
    const expiredRequest = getExpiredRequest();
    expect(expiredRequest?.method).toBe('put');
    expect(expiredRequest?.url).toBe('api/account');
    expect(expiredRequest?.headers.get('Authorization')).toBe('Bearer jwt-A');
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();

    vi.spyOn(campusApi, 'login').mockResolvedValue({ token: 'jwt-B', expiresAt: '2026-10-10T08:00:00Z' });
    vi.spyOn(axios, 'get').mockResolvedValue({ data: anotherAccount } as any);
    fireEvent.change(await screen.findByLabelText('Email'), { target: { value: anotherAccount.email } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'correct horse' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));

    await waitFor(() => expect(screen.getByLabelText('First name')).toHaveProperty('value', anotherAccount.firstName));
    expect(store.getState().authentication.account).toMatchObject({ id: anotherAccount.id });
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
  });

  it('clears an edited draft when the user reloads the current profile after a conflict', async () => {
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    draftState.activate(account.id);
    draftState.set(account.id, 'profile', 'self', {
      firstName: 'Edited name',
      lastName: account.lastName,
      email: account.email,
      preferredLocale: account.preferredLocale,
      expectedVersion: account.version,
    });
    vi.spyOn(campusApi, 'updateAccount').mockRejectedValue({ isAxiosError: true, response: { status: 409 } });
    vi.spyOn(campusApi, 'account').mockResolvedValue({ ...account, firstName: 'Aliya current', version: 2 });

    render(
      <Provider store={store}>
        <MemoryRouter>
          <Profile />
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(screen.getByText('Aliya current')).toBeTruthy());
    const currentProfile = document.querySelector('.cf-current');
    expect(currentProfile).not.toBeNull();
    fireEvent.click(within(currentProfile as HTMLElement).getByRole('button', { name: 'Use these values' }));
    expect(draftState.get(account.id, 'profile', 'self')).toBeUndefined();
  });

  it('localizes required profile validation and does not submit invalid fields', async () => {
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    const update = vi.spyOn(campusApi, 'updateAccount');
    render(
      <Provider store={store}>
        <MemoryRouter>
          <Profile />
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect((await screen.findByRole('alert')).textContent).toBe('This field is required.');
    expect(screen.getByLabelText('First name').getAttribute('aria-describedby')).toBe('cf-profile-error');
    expect(update).not.toHaveBeenCalled();
  });

  it('localizes invalid profile email validation', async () => {
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    const update = vi.spyOn(campusApi, 'updateAccount');
    render(
      <Provider store={store}>
        <MemoryRouter>
          <Profile />
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'not-an-email' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Enter a valid email address.');
    expect(screen.getByLabelText('Email').getAttribute('aria-describedby')).toBe('cf-profile-error');
    expect(update).not.toHaveBeenCalled();
  });

  it('keeps an unknown save blocked until reconciliation succeeds, then permits an explicit rebase', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    const update = vi
      .spyOn(campusApi, 'updateAccount')
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ ...account, firstName: 'Edited name', version: 3 });
    const read = vi
      .spyOn(campusApi, 'account')
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ ...account, firstName: 'Server name', version: 2 });
    render(
      <Provider store={store}>
        <MemoryRouter>
          <Profile />
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Edited name' } });
    const save = screen.getByRole('button', { name: 'Save' });
    fireEvent.click(save);
    expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
    expect((save as HTMLButtonElement).disabled).toBe(true);
    expect(update).toHaveBeenCalledTimes(1);
    expect(read).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: 'Reload current data' }));
    expect(await screen.findByText('This item changed. Reload current data and compare before saving.')).toBeTruthy();
    expect(read).toHaveBeenCalledTimes(2);
    expect(update).toHaveBeenCalledTimes(1);
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('Edited name');

    const currentProfile = document.querySelector('.cf-current');
    fireEvent.click(within(currentProfile as HTMLElement).getByRole('button', { name: 'Keep my edits with the current version' }));
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('Edited name');
    expect((save as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(save);
    await waitFor(() => expect(update).toHaveBeenCalledTimes(2));
    expect(update.mock.calls[1][0]).toMatchObject({ firstName: 'Edited name', expectedVersion: 2 });
  });

  it('applies the saved preferred locale when a read confirms an unknown profile write succeeded', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
        locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
      },
    });
    vi.spyOn(campusApi, 'updateAccount').mockRejectedValue(new Error('offline'));
    vi.spyOn(campusApi, 'account').mockResolvedValue({ ...account, preferredLocale: 'ru', version: 2 });
    render(
      <Provider store={store}>
        <MemoryRouter>
          <Profile />
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(screen.getByLabelText('Language'), { target: { value: 'ru' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect((await screen.findByText('Профиль сохранён.')).textContent).toBe('Профиль сохранён.');
    expect(store.getState().locale.currentLocale).toBe('ru');
    await waitFor(() => expect(document.documentElement.lang).toBe('ru'));
  });
});
