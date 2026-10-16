import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { Storage } from 'react-jhipster';
import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { bindActionCreators } from 'redux';
import type { AccountDTO, NotificationDTO, PageNotificationDTO } from 'app/shared/api/campusflow';
import authentication, {
  accountUpdated,
  clearAuthToken,
  clearAuthentication,
  getAuthSessionEpoch,
  initialState,
  login,
} from 'app/shared/reducers/authentication';
import locale, { updateLocale } from 'app/shared/reducers/locale';
import { campusApi } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { notificationTargetPath, Notifications } from './notifications';
import setupAxiosInterceptors from 'app/config/axios-interceptor';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';

const accountA: AccountDTO = {
  id: 11,
  firstName: 'Aliya',
  lastName: 'A',
  email: 'a@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const accountB: AccountDTO = { ...accountA, id: 12, firstName: 'Mira', email: 'm@example.test' };

const unreadPage = {
  content: [
    {
      id: 9,
      type: 'TASK_ASSIGNED' as const,
      title: 'A task was assigned to you',
      body: 'Open your assigned task.',
      targetType: 'TASK' as const,
      targetId: 28,
      createdAt: '2026-10-09T08:00:00Z',
      version: 1,
    },
  ],
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
};

const renderNotifications = () => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: accountA, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  return {
    store,
    ...render(
      <Provider store={store}>
        <MemoryRouter>
          <Notifications />
        </MemoryRouter>
      </Provider>,
    ),
  };
};

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>(done => {
    resolve = done;
  });
  return { promise, resolve };
};

const defaultAxiosAdapter = axios.defaults.adapter;

describe('notification deadline target paths', () => {
  const deadlineNotification: NotificationDTO = {
    id: 81,
    type: 'DEADLINE_APPROACHING',
    title: 'Deadline approaching',
    body: 'A deadline is approaching.',
    targetType: 'PROJECT',
    targetId: 17,
    createdAt: '2026-10-14T08:00:00Z',
    version: 1,
  };

  it('routes project, task, and milestone reminders to their existing guarded destinations', () => {
    expect(notificationTargetPath(deadlineNotification)).toBe('/projects/17/overview');
    expect(notificationTargetPath({ ...deadlineNotification, targetType: 'TASK', targetId: 28 })).toBe('/tasks/28');
    expect(notificationTargetPath({ ...deadlineNotification, targetType: 'MILESTONE', targetId: 31 })).toBe('/milestones/31');
  });

  it('does not create a target path for an invalid id or unsupported target type', () => {
    expect(notificationTargetPath({ ...deadlineNotification, targetId: 0 })).toBeUndefined();
    expect(notificationTargetPath({ ...deadlineNotification, targetType: 'TEAM' })).toBeUndefined();
  });
});

const unauthorizedError = (config: InternalAxiosRequestConfig) =>
  new AxiosError('Unauthorized', AxiosError.ERR_BAD_REQUEST, config, undefined, {
    config,
    status: 401,
    statusText: 'Unauthorized',
    headers: config.headers,
    data: {},
  });

const conflictError = () => {
  const config = { headers: axios.defaults.headers.common } as InternalAxiosRequestConfig;
  return new AxiosError('Conflict', AxiosError.ERR_BAD_REQUEST, config, undefined, {
    config,
    status: 409,
    statusText: 'Conflict',
    headers: config.headers,
    data: {},
  });
};

afterEach(() => {
  axios.interceptors.request.clear();
  axios.interceptors.response.clear();
  axios.defaults.adapter = defaultAxiosAdapter;
  draftState.clear();
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
  vi.restoreAllMocks();
});

describe('CampusFlow notifications component fixtures', () => {
  it('renders real deadline reminder links for projects, tasks, and milestones', async () => {
    const reminders: NotificationDTO[] = [
      {
        ...unreadPage.content[0],
        id: 21,
        type: 'DEADLINE_APPROACHING',
        title: 'Project deadline',
        targetType: 'PROJECT',
        targetId: 17,
      },
      {
        ...unreadPage.content[0],
        id: 22,
        type: 'DEADLINE_APPROACHING',
        title: 'Task deadline',
        targetType: 'TASK',
        targetId: 28,
      },
      {
        ...unreadPage.content[0],
        id: 23,
        type: 'DEADLINE_APPROACHING',
        title: 'Milestone deadline',
        targetType: 'MILESTONE',
        targetId: 31,
      },
    ];
    vi.spyOn(campusApi, 'notifications').mockResolvedValue({ ...unreadPage, content: reminders });
    renderNotifications();

    await screen.findByText('Project deadline');

    expect(screen.getAllByRole('link', { name: 'Open' }).map(link => link.getAttribute('href'))).toEqual([
      '/projects/17/overview',
      '/tasks/28',
      '/milestones/31',
    ]);
  });

  it('preserves a suspended profile draft when a tokenless refresh after mark-read 401 also receives 401', async () => {
    clearAuthToken();
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, account: accountA, isAuthenticated: true, sessionHasBeenFetched: true },
        locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
      },
    });
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-A');
    draftState.activate(accountA.id);
    draftState.set(accountA.id, 'profile', 'self', { firstName: 'Saved A draft' });

    let unauthenticatedCalls = 0;
    const actions = bindActionCreators({ clearAuthentication }, store.dispatch);
    axios.interceptors.request.clear();
    axios.interceptors.response.clear();
    setupAxiosInterceptors(() => {
      unauthenticatedCalls += 1;
      actions.clearAuthentication('login.error.unauthorized');
    });

    let notificationReads = 0;
    const requests: { method?: string; path: string; authorization?: string }[] = [];
    axios.defaults.adapter = config => {
      const method = config.method?.toLowerCase();
      const path = new URL(config.url ?? '', 'http://localhost').pathname;
      const authorization = config.headers.get('Authorization') || undefined;
      requests.push({ method, path, authorization });
      const response = (status: number, data: unknown) => ({
        config,
        data,
        headers: config.headers,
        status,
        statusText: status === 401 ? 'Unauthorized' : 'OK',
      });

      if (method === 'get' && path === '/api/notifications') {
        notificationReads += 1;
        return notificationReads === 1 ? Promise.resolve(response(200, unreadPage)) : Promise.reject(unauthorizedError(config));
      }
      if (method === 'post' && path === '/api/notifications/9/read') return Promise.reject(unauthorizedError(config));
      if (method === 'post' && path === '/api/auth/login') {
        return Promise.resolve(response(200, { token: 'jwt-A-again', expiresAt: '2026-10-10T08:00:00Z' }));
      }
      if (method === 'get' && path === '/api/account') return Promise.resolve(response(200, accountA));
      return Promise.reject(new Error(`Unexpected fixture request: ${method} ${path}`));
    };

    const view = render(
      <Provider store={store}>
        <MemoryRouter>
          <Notifications />
        </MemoryRouter>
      </Provider>,
    );
    const markReadButton = await screen.findByRole('button', { name: 'Mark as read' });
    await act(async () => {
      fireEvent.click(markReadButton);
      await waitFor(() => expect(store.getState().authentication.isAuthenticated).toBe(false));
      view.unmount();
    });
    expect(notificationReads).toBe(1);
    expect(screen.queryByText('A task was assigned to you')).toBeNull();
    expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();

    expect(requests.slice(0, 2)).toEqual([
      { method: 'get', path: '/api/notifications', authorization: 'Bearer jwt-A' },
      { method: 'post', path: '/api/notifications/9/read', authorization: 'Bearer jwt-A' },
    ]);
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(store.getState().authentication).toMatchObject({ isAuthenticated: false, account: {} });
    expect(draftState.get(accountA.id, 'profile', 'self')).toBeUndefined();
    expect.soft(unauthenticatedCalls).toBe(1);

    expect(await store.dispatch(login(accountA.email, 'password'))).toBe('authenticated');
    expect(draftState.get(accountA.id, 'profile', 'self')).toEqual({ firstName: 'Saved A draft' });
  });

  it('shows a loading error instead of a successful empty state when the API fails', async () => {
    vi.spyOn(campusApi, 'notifications').mockRejectedValue(new Error('offline'));
    renderNotifications();
    expect((await screen.findByText('Could not load data. Try again.')).textContent).toBe('Could not load data. Try again.');
    expect(screen.queryByText('Nothing here yet.')).toBeNull();
  });

  it('re-reads current notification state before reporting a failed mark-read write', async () => {
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockResolvedValueOnce(unreadPage)
      .mockResolvedValueOnce({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
      })
      .mockResolvedValueOnce({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
      });
    vi.spyOn(campusApi, 'markRead').mockRejectedValue(new Error('offline'));
    renderNotifications();
    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    expect(screen.queryByRole('button', { name: 'Mark as read' })).toBeNull();
    expect(screen.queryByText('Could not load data. Try again.')).toBeNull();
  });

  it('keeps a write outcome unknown until a later state reload succeeds', async () => {
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockResolvedValueOnce(unreadPage)
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
      })
      .mockResolvedValueOnce({
        ...unreadPage,
        content: [],
        totalElements: 0,
        totalPages: 0,
      });
    vi.spyOn(campusApi, 'markRead').mockRejectedValue(new Error('offline'));
    renderNotifications();
    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
    expect(screen.getByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Reload current data' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Mark as read' })).toBeNull();
  });

  it('reconciles a lost unread mark-read response by finding the same ID on a later unfiltered page', async () => {
    const alreadyRead = { ...unreadPage.content[0], id: 20, title: 'Another read notification', readAt: '2026-10-09T07:00:00Z' };
    const readTarget = { ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' };
    const allPageZero: PageNotificationDTO = {
      ...unreadPage,
      content: [alreadyRead],
      totalElements: 21,
      totalPages: 2,
    };
    const allPageOne: PageNotificationDTO = {
      ...unreadPage,
      content: [readTarget],
      page: 1,
      totalElements: 21,
      totalPages: 2,
    };
    const emptyUnreadPage: PageNotificationDTO = { ...unreadPage, content: [], totalElements: 0, totalPages: 0 };
    let unreadLoads = 0;
    let markAttempted = false;
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation((requestedPage = 0, options = {}) => {
      if (options.unreadOnly) {
        unreadLoads += 1;
        return Promise.resolve(unreadLoads === 1 ? unreadPage : emptyUnreadPage);
      }
      if (!markAttempted) return Promise.resolve(unreadPage);
      return Promise.resolve(requestedPage === 0 ? allPageZero : allPageOne);
    });
    const mark = vi.spyOn(campusApi, 'markRead').mockImplementation(() => {
      markAttempted = true;
      return Promise.reject(new Error('response lost after commit'));
    });
    renderNotifications();
    await screen.findByText('A task was assigned to you');
    fireEvent.change(screen.getByRole('combobox', { name: 'Show notifications' }), { target: { value: 'unread' } });
    await waitFor(() =>
      expect(list).toHaveBeenCalledWith(0, expect.objectContaining({ unreadOnly: true, signal: expect.any(AbortSignal) })),
    );

    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));

    await waitFor(() =>
      expect(list).toHaveBeenCalledWith(1, expect.objectContaining({ unreadOnly: false, signal: expect.any(AbortSignal) })),
    );
    await waitFor(() => expect(list).toHaveBeenCalledTimes(5));
    expect(mark).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();
    expect(screen.queryByText('A task was assigned to you')).toBeNull();
    expect(screen.queryByText('Another read notification')).toBeNull();
    expect(list.mock.calls.some(([requestedPage, options]) => requestedPage === 1 && options?.unreadOnly === false)).toBe(true);
  });

  it('does not treat a missing notification as a confirmed successful mark-read', async () => {
    let markAttempted = false;
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation((requestedPage = 0) => {
      if (!markAttempted) return Promise.resolve(unreadPage);
      return Promise.resolve({
        ...unreadPage,
        content: requestedPage === 0 ? [{ ...unreadPage.content[0], id: 20 }] : [],
        page: requestedPage,
        totalElements: 21,
        totalPages: 2,
      });
    });
    const mark = vi.spyOn(campusApi, 'markRead').mockImplementation(() => {
      markAttempted = true;
      return Promise.reject(new Error('offline'));
    });
    renderNotifications();
    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));
    expect(await screen.findByText('The result is unknown. Load current data before trying again.')).toBeTruthy();
    expect(list).toHaveBeenCalledWith(1, expect.objectContaining({ unreadOnly: false, signal: expect.any(AbortSignal) }));
    expect(mark).toHaveBeenCalledTimes(1);
    expect((screen.getByRole('button', { name: 'Mark as read' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('keeps an unresolved mark-read ID blocked after changing the notification filter', async () => {
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockResolvedValueOnce(unreadPage)
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValue(unreadPage);
    const mark = vi.spyOn(campusApi, 'markRead').mockRejectedValue(new Error('response lost'));
    renderNotifications();
    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
    expect(mark).toHaveBeenCalledTimes(1);

    fireEvent.change(screen.getByRole('combobox', { name: 'Show notifications' }), { target: { value: 'unread' } });
    await waitFor(() =>
      expect(list).toHaveBeenCalledWith(0, expect.objectContaining({ unreadOnly: true, signal: expect.any(AbortSignal) })),
    );
    await screen.findByText('The result is unknown. Load current data before trying again.');

    expect((screen.getByRole('button', { name: 'Mark as read' }) as HTMLButtonElement).disabled).toBe(true);
    expect(mark).toHaveBeenCalledTimes(1);
  });

  it.each(['filter', 'page'] as const)('continues a pending mark-read reconciliation across a %s change', async change => {
    const reconciliation = deferred<PageNotificationDTO>();
    const unreadAfterRead: PageNotificationDTO = { ...unreadPage, content: [], totalElements: 0, totalPages: 0 };
    const twoPageUnread: PageNotificationDTO = { ...unreadPage, totalPages: 2 };
    const pageOneUnread: PageNotificationDTO = { ...twoPageUnread, page: 1 };
    const pageOneRead: PageNotificationDTO = {
      ...pageOneUnread,
      content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
    };
    let unreadLoads = 0;
    let allLoads = 0;
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation((page = 0, options = {}) => {
      if (options.unreadOnly) {
        expect(page).toBe(0);
        unreadLoads += 1;
        return Promise.resolve(unreadLoads === 1 ? unreadPage : unreadAfterRead);
      }
      allLoads += 1;
      if (allLoads === 1) return Promise.resolve(twoPageUnread);
      if (allLoads === 2) return reconciliation.promise;
      if (page === 1) return Promise.resolve(allLoads === 3 ? pageOneUnread : pageOneRead);
      return Promise.resolve(pageOneRead);
    });
    const mark = vi.spyOn(campusApi, 'markRead').mockRejectedValue(new Error('response lost'));
    renderNotifications();
    await screen.findByText('A task was assigned to you');
    fireEvent.click(screen.getByRole('button', { name: 'Mark as read' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));

    if (change === 'filter') {
      fireEvent.change(screen.getByRole('combobox', { name: 'Show notifications' }), { target: { value: 'unread' } });
      await waitFor(() =>
        expect(list).toHaveBeenCalledWith(0, expect.objectContaining({ unreadOnly: true, signal: expect.any(AbortSignal) })),
      );
    } else {
      fireEvent.click(screen.getByRole('button', { name: 'Next' }));
      await waitFor(() =>
        expect(list).toHaveBeenCalledWith(1, expect.objectContaining({ unreadOnly: false, signal: expect.any(AbortSignal) })),
      );
    }
    const noticeButton = screen.getByText('A task was assigned to you').closest('li')?.querySelector('button') as HTMLButtonElement;
    expect(noticeButton.disabled).toBe(true);

    await act(async () => {
      reconciliation.resolve({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
      });
      await reconciliation.promise;
    });
    await waitFor(() => expect(list).toHaveBeenCalledTimes(4));

    expect(mark).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Mark as read' })).toBeNull();
  });

  it('keeps a different unread notification actionable while an earlier ID remains unknown', async () => {
    const otherUnread = { ...unreadPage.content[0], id: 10, title: 'Another unread notification' };
    const pageWithTwoUnread: PageNotificationDTO = { ...unreadPage, content: [unreadPage.content[0], otherUnread], totalElements: 2 };
    const pageAfterOtherRead: PageNotificationDTO = {
      ...pageWithTwoUnread,
      content: [unreadPage.content[0], { ...otherUnread, readAt: '2026-10-09T08:10:00Z' }],
    };
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockResolvedValueOnce(pageWithTwoUnread)
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValue(pageAfterOtherRead);
    const mark = vi.spyOn(campusApi, 'markRead').mockImplementation((id, version, signal) => {
      expect(version).toBe(otherUnread.version);
      expect(signal).toBeInstanceOf(AbortSignal);
      return id === 9 ? Promise.reject(new Error('response lost')) : Promise.resolve({ ...otherUnread, readAt: '2026-10-09T08:10:00Z' });
    });
    renderNotifications();
    await screen.findByText('Another unread notification');
    const firstRow = screen.getByText('A task was assigned to you').closest('li');
    const secondRow = screen.getByText('Another unread notification').closest('li');
    fireEvent.click(firstRow?.querySelector('button') as HTMLButtonElement);
    await screen.findByText('The result is unknown. Load current data before trying again.');
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));

    expect((firstRow?.querySelector('button') as HTMLButtonElement).disabled).toBe(true);
    expect((secondRow?.querySelector('button') as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(secondRow?.querySelector('button') as HTMLButtonElement);
    await waitFor(() => expect(mark).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));

    expect(mark.mock.calls.map(([id]) => id)).toEqual([9, 10]);
    expect((screen.getByText('A task was assigned to you').closest('li')?.querySelector('button') as HTMLButtonElement).disabled).toBe(
      true,
    );
    expect(screen.queryByRole('button', { name: 'Mark as read' })).toBeTruthy();
  });

  it('keeps another notification actionable while one ID reconciliation is pending', async () => {
    const pendingReconciliation = deferred<PageNotificationDTO>();
    const otherUnread = { ...unreadPage.content[0], id: 10, title: 'Another unread notification' };
    const pageWithTwoUnread: PageNotificationDTO = { ...unreadPage, content: [unreadPage.content[0], otherUnread], totalElements: 2 };
    const pageAfterOtherRead: PageNotificationDTO = {
      ...pageWithTwoUnread,
      content: [unreadPage.content[0], { ...otherUnread, readAt: '2026-10-09T08:10:00Z' }],
    };
    let listCalls = 0;
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation(() => {
      listCalls += 1;
      return listCalls === 1
        ? Promise.resolve(pageWithTwoUnread)
        : listCalls === 2
          ? pendingReconciliation.promise
          : Promise.resolve(pageAfterOtherRead);
    });
    const mark = vi
      .spyOn(campusApi, 'markRead')
      .mockImplementation(id =>
        id === 9 ? Promise.reject(new Error('response lost')) : Promise.resolve({ ...otherUnread, readAt: '2026-10-09T08:10:00Z' }),
      );
    renderNotifications();
    await screen.findByText('Another unread notification');
    fireEvent.click(screen.getByText('A task was assigned to you').closest('li')?.querySelector('button') as HTMLButtonElement);
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));

    const secondButton = screen.getByText('Another unread notification').closest('li')?.querySelector('button') as HTMLButtonElement;
    expect(secondButton.disabled).toBe(false);
    fireEvent.click(secondButton);
    await waitFor(() => expect(mark).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));

    await act(async () => {
      pendingReconciliation.resolve({
        ...pageWithTwoUnread,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }, otherUnread],
      });
      await pendingReconciliation.promise;
    });
    await waitFor(() => expect(list).toHaveBeenCalledTimes(4));

    expect(mark.mock.calls.map(([id]) => id)).toEqual([9, 10]);
    expect(screen.queryByText('The result is unknown. Load current data before trying again.')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Mark as read' })).toBeTruthy();
  });

  it('drops a late mark-read reconciliation after the authenticated account changes', async () => {
    const pendingReconciliation = deferred<PageNotificationDTO>();
    let listCalls = 0;
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation((requestedPage = 0, options = {}) => {
      listCalls += 1;
      if (listCalls === 1) return Promise.resolve(unreadPage);
      if (listCalls === 2) return Promise.resolve(unreadPage);
      if (!options.unreadOnly) return pendingReconciliation.promise;
      return Promise.resolve({
        ...unreadPage,
        page: requestedPage,
        content: [{ ...unreadPage.content[0], title: 'Current account notice' }],
      });
    });
    vi.spyOn(campusApi, 'markRead').mockRejectedValue(new Error('offline'));
    const { store } = renderNotifications();
    await screen.findByText('A task was assigned to you');
    fireEvent.change(screen.getByRole('combobox', { name: 'Show notifications' }), { target: { value: 'unread' } });
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));

    act(() => store.dispatch(accountUpdated({ account: accountB, sessionEpoch: getAuthSessionEpoch() })));
    expect(await screen.findByText('Current account notice')).toBeTruthy();
    await act(async () => {
      pendingReconciliation.resolve({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
      });
      await Promise.resolve();
    });

    expect(screen.queryByText('A task was assigned to you')).toBeNull();
    expect(screen.queryByText('Current account notice')).toBeTruthy();
  });

  it('disables pagination while loading and ignores an older page response that arrives last', async () => {
    const makePage = (title: string, page: number) => ({
      ...unreadPage,
      content: [{ ...unreadPage.content[0], title }],
      page,
      totalPages: 3,
    });
    const older = deferred<typeof unreadPage>();
    const newer = deferred<typeof unreadPage>();
    const pageOneRequests: (typeof older)[] = [];
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation(page => {
      if (page === 0) return Promise.resolve(makePage('First page data', 0));
      const request = pageOneRequests.length === 0 ? older : newer;
      pageOneRequests.push(request);
      return request.promise;
    });
    const { store } = renderNotifications();
    await screen.findByText('First page data');
    const next = screen.getByRole('button', { name: 'Next' });
    fireEvent.click(next);
    expect(screen.getByText('Loading…')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Next' })).toBeNull();
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));

    act(() => store.dispatch(updateLocale('ru')));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    await act(async () => {
      newer.resolve(makePage('Current page data', 1));
      await Promise.resolve();
    });
    expect(await screen.findByText('Current page data')).toBeTruthy();
    await act(async () => {
      older.resolve(makePage('Stale page data', 1));
      await Promise.resolve();
    });
    expect(screen.getByText('Current page data')).toBeTruthy();
    expect(screen.queryByText('Stale page data')).toBeNull();
  });

  it('reloads the active page when a delayed mark-read completes after pagination', async () => {
    const pageOneAtNavigation = deferred<typeof unreadPage>();
    const pageOneAfterWrite = deferred<typeof unreadPage>();
    const pageOneRequests: (typeof pageOneAtNavigation)[] = [];
    const pageOneResult = (title: string) => ({
      ...unreadPage,
      content: [{ ...unreadPage.content[0], id: 10, title }],
      page: 1,
      totalPages: 2,
    });
    const list = vi.spyOn(campusApi, 'notifications').mockImplementation(page => {
      if (page === 0) return Promise.resolve({ ...unreadPage, totalPages: 2 });
      const request = pageOneRequests.length === 0 ? pageOneAtNavigation : pageOneAfterWrite;
      pageOneRequests.push(request);
      return request.promise;
    });
    const mark = deferred<NotificationDTO>();
    vi.spyOn(campusApi, 'markRead').mockReturnValue(mark.promise);
    renderNotifications();
    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));

    await act(async () => {
      mark.resolve({ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' });
      await mark.promise;
    });
    await waitFor(() => expect(list).toHaveBeenCalledTimes(3));
    await act(async () => {
      pageOneAtNavigation.resolve(pageOneResult('Stale page after navigation'));
      await Promise.resolve();
    });
    expect(screen.getByText('Loading…')).toBeTruthy();

    await act(async () => {
      pageOneAfterWrite.resolve(pageOneResult('Current page after write'));
      await Promise.resolve();
    });
    expect(await screen.findByText('Current page after write')).toBeTruthy();
    expect(screen.queryByText('Stale page after navigation')).toBeNull();
    expect(screen.queryByText('Loading…')).toBeNull();
    expect(screen.getByText('Page 2 of 2')).toBeTruthy();
  });

  it('filters unread notifications with the server query and resets pagination', async () => {
    const list = vi.spyOn(campusApi, 'notifications').mockResolvedValue({ ...unreadPage, page: 0 });
    renderNotifications();
    await screen.findByText('A task was assigned to you');

    fireEvent.change(screen.getByRole('combobox', { name: 'Show notifications' }), { target: { value: 'unread' } });

    await waitFor(() =>
      expect(list).toHaveBeenLastCalledWith(0, expect.objectContaining({ unreadOnly: true, signal: expect.any(AbortSignal) })),
    );
  });

  it('drops a late private response after the authenticated account changes', async () => {
    const oldAccountResponse = deferred<PageNotificationDTO>();
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockImplementationOnce(() => oldAccountResponse.promise)
      .mockResolvedValueOnce({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], title: 'Current account notice' }],
      });
    const { store } = renderNotifications();
    await waitFor(() => expect(list).toHaveBeenCalledTimes(1));

    act(() => store.dispatch(accountUpdated({ account: accountB, sessionEpoch: getAuthSessionEpoch() })));
    expect(screen.queryByText('A task was assigned to you')).toBeNull();
    expect(await screen.findByText('Current account notice')).toBeTruthy();

    await act(async () => {
      oldAccountResponse.resolve({ ...unreadPage, content: [{ ...unreadPage.content[0], title: 'Private old account notice' }] });
      await Promise.resolve();
    });
    expect(screen.queryByText('Private old account notice')).toBeNull();
    expect(screen.getByText('Current account notice')).toBeTruthy();
  });

  it('never links a former mentor assignment notice to its hidden project target', async () => {
    vi.spyOn(campusApi, 'notifications').mockResolvedValue({
      ...unreadPage,
      content: [
        {
          ...unreadPage.content[0],
          type: 'MENTOR_ASSIGNMENT_ENDED',
          targetType: 'PROJECT',
          targetId: 401,
          title: 'Assignment ended',
          body: 'Your assignment ended.',
        },
      ],
    });
    renderNotifications();

    await screen.findByText('Assignment ended');

    expect(screen.queryByRole('link', { name: 'Open' })).toBeNull();
  });

  it('prevents a second mark-read request while the first write is pending', async () => {
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockResolvedValueOnce(unreadPage)
      .mockResolvedValueOnce({
        ...unreadPage,
        content: [{ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' }],
      });
    const write = deferred<NotificationDTO>();
    const mark = vi.spyOn(campusApi, 'markRead').mockReturnValue(write.promise);
    renderNotifications();

    const button = await screen.findByRole('button', { name: 'Mark as read' });
    fireEvent.click(button);
    await waitFor(() => expect(mark).toHaveBeenCalledTimes(1));
    expect((button as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(button);
    expect(mark).toHaveBeenCalledTimes(1);

    await act(async () => {
      write.resolve({ ...unreadPage.content[0], readAt: '2026-10-09T08:10:00Z' });
      await write.promise;
    });
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));
  });

  it('reconciles a 409 against current server values and keeps the notification action available', async () => {
    const list = vi
      .spyOn(campusApi, 'notifications')
      .mockResolvedValueOnce(unreadPage)
      .mockResolvedValueOnce({ ...unreadPage, content: [{ ...unreadPage.content[0], version: 2 }] });
    vi.spyOn(campusApi, 'markRead').mockRejectedValue(conflictError());
    renderNotifications();

    fireEvent.click(await screen.findByRole('button', { name: 'Mark as read' }));

    expect(await screen.findByText('This item changed. Reload current data and compare before saving.')).toBeTruthy();
    expect(await screen.findByRole('button', { name: 'Mark as read' })).toBeTruthy();
    expect(list).toHaveBeenCalledTimes(2);
  });
});
