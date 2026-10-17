import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import axios from 'axios';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, useLocation } from 'react-router';
import { Storage } from 'react-jhipster';
import authentication, { initialState, login, logout } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import { campusApi } from '../shared/api-client';
import { Profile } from '../account/profile';
import { AppShell, navigationFor } from '../shell/app-shell';

const account = {
  id: 1,
  firstName: 'Aliya',
  lastName: 'Nur',
  email: 'user@example.test',
  role: 'STUDENT' as const,
  preferredLocale: 'en' as const,
  enabled: true,
  version: 3,
};

const store = () =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account,
      },
      locale: { currentLocale: 'kk', loadedKeys: [], lastChange: 0 },
    },
  });

const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((done, fail) => {
    resolve = done;
    reject = fail;
  });
  return { promise, resolve, reject };
};

const RouterLocation = () => {
  const location = useLocation();
  return <output data-testid="router-location">{`${location.pathname}${location.search}${location.hash}`}</output>;
};

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
  Storage.session.remove('locale');
  window.localStorage.removeItem('campusflow.sidebar.collapsed');
});

describe('CampusFlow shell', () => {
  const renderShell = (initialEntry = '/') =>
    render(
      <Provider store={store()}>
        <MemoryRouter initialEntries={[initialEntry]}>
          <AppShell>
            <h1>Content</h1>
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );

  it.each([
    ['/projects/12/overview', 'Жобалар'],
    ['/teams/find/available', 'Топ табу'],
    ['/teams/12', 'Топтар'],
    ['/projects-archive', 'Шолу'],
  ])('names the current section for %s without matching a sibling path', (path, expected) => {
    renderShell(path);
    expect(document.querySelector('.cf-section-name')?.textContent).toBe(expected);
  });

  it.each([
    ['/teams/find', 'Топ табу'],
    ['/teams/find/available', 'Топ табу'],
    ['/teams/12', 'Топтар'],
  ])('marks exactly one current navigation link at %s', (path, expected) => {
    renderShell(path);
    const desktopNav = document.querySelector('#cf-desktop-nav') as HTMLElement;
    const current = within(desktopNav)
      .getAllByRole('link')
      .filter(link => link.getAttribute('aria-current') === 'page');
    expect(current).toHaveLength(1);
    expect(current[0].textContent).toBe(expected);
    expect(
      within(desktopNav)
        .getAllByRole('link')
        .filter(link => link.classList.contains('active')),
    ).toEqual(current);
  });

  it('collapses desktop navigation, keeps link names, and restores the setting after remount', () => {
    const view = renderShell();
    const desktopNav = document.querySelector('.cf-sidebar nav') as HTMLElement;
    const button = within(document.querySelector('.cf-sidebar') as HTMLElement).getByRole('button', { name: 'Бүйірлік мәзірді жию' });
    fireEvent.click(button);
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(document.querySelector('.cf-sidebar')?.classList.contains('collapsed')).toBe(true);
    expect(within(desktopNav).getByRole('link', { name: 'Жобалар' })).toBeTruthy();
    expect(window.localStorage.getItem('campusflow.sidebar.collapsed')).toBe('true');

    view.unmount();
    renderShell();
    const restored = within(document.querySelector('.cf-sidebar') as HTMLElement).getByRole('button', { name: 'Бүйірлік мәзірді жаю' });
    expect(restored.getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(restored);
    expect(restored.getAttribute('aria-expanded')).toBe('true');
    expect(window.localStorage.getItem('campusflow.sidebar.collapsed')).toBe('false');
  });

  it('keeps one localized accessible name on focused collapsed navigation links', () => {
    renderShell();
    const sidebar = document.querySelector('.cf-sidebar') as HTMLElement;
    fireEvent.click(within(sidebar).getByRole('button', { name: 'Бүйірлік мәзірді жию' }));
    const nav = within(sidebar).getByRole('navigation');
    for (const [name, path] of [
      ['Шолу', '/'],
      ['Хабарландырулар', '/notifications'],
    ]) {
      const link = within(nav).getByRole('link', { name });
      link.focus();
      expect(link.getAttribute('href')).toBe(path);
      expect(link.getAttribute('aria-label')).toBe(name);
      expect(within(nav).queryByRole('link', { name: `${name} ${name}` })).toBeNull();
    }
  });

  it('ignores corrupt or denied sidebar storage and still allows collapse', () => {
    window.localStorage.setItem('campusflow.sidebar.collapsed', 'broken');
    const denied = vi.spyOn(window.localStorage, 'setItem').mockImplementation(() => {
      throw new DOMException('Storage denied', 'SecurityError');
    });
    renderShell();
    const button = within(document.querySelector('.cf-sidebar') as HTMLElement).getByRole('button', { name: 'Бүйірлік мәзірді жию' });
    expect(button.getAttribute('aria-expanded')).toBe('true');
    fireEvent.click(button);
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(denied).toHaveBeenCalled();
    denied.mockRestore();
  });

  it('starts expanded when sidebar storage cannot be read', () => {
    const denied = vi.spyOn(window.localStorage, 'getItem').mockImplementation(() => {
      throw new DOMException('Storage denied', 'SecurityError');
    });
    renderShell();
    const button = within(document.querySelector('.cf-sidebar') as HTMLElement).getByRole('button', { name: 'Бүйірлік мәзірді жию' });
    expect(button.getAttribute('aria-expanded')).toBe('true');
    denied.mockRestore();
  });

  it('keeps mobile drawer behavior independent from a collapsed desktop sidebar', () => {
    window.localStorage.setItem('campusflow.sidebar.collapsed', 'true');
    renderShell();
    const desktopButton = within(document.querySelector('.cf-sidebar') as HTMLElement).getByRole('button', {
      name: 'Бүйірлік мәзірді жаю',
    });
    const mobileButton = screen.getByRole('button', { name: 'Мәзір' });
    fireEvent.click(mobileButton);
    expect(mobileButton.getAttribute('aria-expanded')).toBe('true');
    expect(desktopButton.getAttribute('aria-expanded')).toBe('false');
    fireEvent.keyDown(document.querySelector('#cf-mobile-nav') as HTMLElement, { key: 'Escape' });
    expect(mobileButton.getAttribute('aria-expanded')).toBe('false');
    expect(desktopButton.getAttribute('aria-expanded')).toBe('false');
  });

  it('reopens desktop content when the viewport leaves mobile mode', () => {
    let change: ((event: MediaQueryListEvent) => void) | undefined;
    const media = {
      matches: false,
      addEventListener: vi.fn((_type: string, listener: (event: MediaQueryListEvent) => void) => {
        change = listener;
      }),
      removeEventListener: vi.fn(),
    };
    vi.stubGlobal(
      'matchMedia',
      vi.fn(() => media),
    );
    renderShell();
    fireEvent.click(screen.getByRole('button', { name: 'Мәзір' }));
    expect(screen.getByRole('main').hasAttribute('inert')).toBe(true);
    act(() => change?.({ matches: true } as MediaQueryListEvent));
    expect(screen.getByRole('main').hasAttribute('inert')).toBe(false);
    expect(document.activeElement).toBe(screen.getByRole('main'));
  });

  it.each(['toggle', 'collapsed link'])('moves focus from the desktop sidebar %s to the visible mobile menu on resize', target => {
    let change: ((event: MediaQueryListEvent) => void) | undefined;
    vi.stubGlobal(
      'matchMedia',
      vi.fn(() => ({
        matches: true,
        addEventListener(_type: string, listener: (event: MediaQueryListEvent) => void) {
          change = listener;
        },
        removeEventListener: vi.fn(),
      })),
    );
    renderShell();
    const sidebar = document.querySelector('.cf-sidebar') as HTMLElement;
    const toggle = within(sidebar).getByRole('button', { name: 'Бүйірлік мәзірді жию' });
    if (target === 'collapsed link') fireEvent.click(toggle);
    const focused = target === 'toggle' ? toggle : within(sidebar).getByRole('link', { name: 'Жобалар' });
    focused.focus();
    expect(sidebar.contains(document.activeElement)).toBe(true);
    act(() => change?.({ matches: false } as MediaQueryListEvent));
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Мәзір' }));
  });

  it('does not steal focus outside the sidebar when entering mobile mode', () => {
    let change: ((event: MediaQueryListEvent) => void) | undefined;
    vi.stubGlobal(
      'matchMedia',
      vi.fn(() => ({
        matches: true,
        addEventListener(_type: string, listener: (event: MediaQueryListEvent) => void) {
          change = listener;
        },
        removeEventListener: vi.fn(),
      })),
    );
    renderShell();
    screen.getByRole('main').focus();
    act(() => change?.({ matches: false } as MediaQueryListEvent));
    expect(document.activeElement).toBe(screen.getByRole('main'));
  });

  it('recovers focus when the browser blurs the sidebar before reporting a mobile breakpoint', () => {
    let change: ((event: MediaQueryListEvent) => void) | undefined;
    vi.stubGlobal(
      'matchMedia',
      vi.fn(() => ({
        matches: true,
        addEventListener(_type: string, listener: (event: MediaQueryListEvent) => void) {
          change = listener;
        },
        removeEventListener: vi.fn(),
      })),
    );
    renderShell();
    const desktopLink = within(document.querySelector('.cf-sidebar') as HTMLElement).getByRole('link', { name: 'Жобалар' });
    desktopLink.focus();
    desktopLink.blur();
    expect(document.activeElement).toBe(document.body);
    act(() => change?.({ matches: false } as MediaQueryListEvent));
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Мәзір' }));
  });

  it('keeps role navigation separate', () => {
    expect(navigationFor('STUDENT').map(item => item.to)).toContain('/my-tasks');
    expect(navigationFor('STUDENT').map(item => item.to)).toContain('/leader/task-reviews');
    expect(navigationFor('MENTOR').map(item => item.to)).not.toContain('/my-tasks');
    expect(navigationFor('MENTOR').map(item => item.to)).toContain('/mentor/reviews');
    expect(navigationFor('ADMIN').map(item => item.to)).toContain('/admin/users');
    expect(navigationFor('ADMIN').map(item => item.to)).toContain('/admin/projects');
    expect(navigationFor('ADMIN').map(item => item.to)).toContain('/admin/teams');
    expect(navigationFor('STUDENT').map(item => item.to)).not.toContain('/admin/users');
  });

  it.each([
    ['/login?return=%2Fprojects&locale=ru', '/login?return=%2Fprojects&locale=ru#cf-main'],
    ['/account/register?invite=CF-42&locale=kk', '/account/register?invite=CF-42&locale=kk#cf-main'],
  ])('keeps the %s route and query when the skip link focuses main', (initialEntry, expectedTarget) => {
    const base = document.createElement('base');
    base.href = '/';
    document.head.append(base);

    try {
      render(
        <Provider store={store()}>
          <MemoryRouter initialEntries={[initialEntry]}>
            <RouterLocation />
            <AppShell>
              <h1>Content</h1>
            </AppShell>
          </MemoryRouter>
        </Provider>,
      );

      const skipLink = screen.getByRole('link', { name: 'Негізгі мазмұнға өту' });
      expect(skipLink.getAttribute('href')).toBe(expectedTarget);
      expect(skipLink.href).toBe(new URL(expectedTarget, document.baseURI).href);

      fireEvent.click(skipLink);

      expect(screen.getByRole('main')).toBe(document.activeElement);
      expect(screen.getByTestId('router-location').textContent).toBe(expectedTarget);
    } finally {
      base.remove();
    }
  });

  it('opens mobile navigation, focuses it, and returns focus on Escape', () => {
    render(
      <Provider store={store()}>
        <MemoryRouter>
          <AppShell>
            <h1>Content</h1>
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );
    const button = screen.getByRole('button', { name: 'Мәзір' });
    fireEvent.click(button);
    expect(button.getAttribute('aria-expanded')).toBe('true');
    const nav = document.querySelector('#cf-mobile-nav') as HTMLElement;
    expect(nav.contains(document.activeElement)).toBe(true);
    fireEvent.keyDown(nav, { key: 'Escape' });
    expect(button).toBe(document.activeElement);
    expect(document.querySelector('#cf-mobile-nav')?.getAttribute('inert')).not.toBeNull();
  });

  it('returns focus to the mobile menu button after route navigation', () => {
    render(
      <Provider store={store()}>
        <MemoryRouter>
          <AppShell>
            <h1>Content</h1>
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );
    const button = screen.getByRole('button', { name: 'Мәзір' });
    fireEvent.click(button);
    const mobileNav = document.querySelector('#cf-mobile-nav') as HTMLElement;
    fireEvent.click(within(mobileNav).getByRole('link', { name: 'Жобалар' }));
    expect(button).toBe(document.activeElement);
  });

  it('persists an authenticated language selection through the canonical profile update', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    const update = vi.spyOn(campusApi, 'updateAccount').mockResolvedValue({ ...account, preferredLocale: 'ru', version: 4 });
    render(
      <Provider store={store()}>
        <MemoryRouter>
          <AppShell>
            <Profile />
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(screen.getByLabelText('Аты'), { target: { value: 'Unsaved form text' } });
    fireEvent.change(document.querySelector('.cf-language select') as HTMLSelectElement, { target: { value: 'ru' } });

    await waitFor(() =>
      expect(update).toHaveBeenCalledWith({
        firstName: account.firstName,
        lastName: account.lastName,
        email: account.email,
        preferredLocale: 'ru',
        expectedVersion: account.version,
      }),
    );
    expect((await screen.findByText('Язык профиля сохранён.')).textContent).toBe('Язык профиля сохранён.');
    expect((screen.getByLabelText('Имя') as HTMLInputElement).value).toBe('Unsaved form text');
  });

  it('re-reads the profile and reports a conflict when the language preference save conflicts', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    const update = vi.spyOn(campusApi, 'updateAccount').mockRejectedValue({ isAxiosError: true, response: { status: 409 } });
    const read = vi.spyOn(campusApi, 'account').mockResolvedValue({ ...account, lastName: 'Current name', version: 4 });
    render(
      <Provider store={store()}>
        <MemoryRouter>
          <AppShell>
            <Profile />
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(screen.getByLabelText('Аты'), { target: { value: 'Unsaved form text' } });
    fireEvent.change(document.querySelector('.cf-language select') as HTMLSelectElement, { target: { value: 'ru' } });

    expect((await screen.findByText('Профиль изменился до сохранения выбранного языка.')).textContent).toBe(
      'Профиль изменился до сохранения выбранного языка.',
    );
    expect(read).toHaveBeenCalledTimes(1);
    expect(update).toHaveBeenCalledTimes(1);
    expect((screen.getByLabelText('Имя') as HTMLInputElement).value).toBe('Unsaved form text');
    expect((document.querySelector('.cf-language select') as HTMLSelectElement).value).toBe('ru');
  });

  it('does not reuse account A language retry data after account B signs in', async () => {
    const appStore = store();
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-a');
    const accountAOnServer = { ...account, lastName: 'Current A', version: 4 };
    const accountB = {
      ...account,
      id: 2,
      firstName: 'Bota',
      lastName: 'Bermek',
      email: 'bota@example.test',
      preferredLocale: 'kk' as const,
      version: 8,
    };
    const tokensAtWrite: (string | undefined)[] = [];
    const update = vi
      .spyOn(campusApi, 'updateAccount')
      .mockImplementationOnce(() => {
        tokensAtWrite.push(Storage.session.get(AUTHENTICATION_TOKEN_KEY));
        return Promise.reject(Object.assign(new Error('Conflict'), { isAxiosError: true, response: { status: 409 } }));
      })
      .mockImplementationOnce(() => {
        tokensAtWrite.push(Storage.session.get(AUTHENTICATION_TOKEN_KEY));
        return Promise.resolve({ ...accountB, preferredLocale: 'en', version: 9 });
      });
    vi.spyOn(campusApi, 'account').mockResolvedValueOnce(accountAOnServer);
    vi.spyOn(axios, 'get').mockResolvedValue({ data: accountB });
    vi.spyOn(campusApi, 'logout').mockResolvedValue(undefined);
    vi.spyOn(campusApi, 'login').mockResolvedValue({ token: 'jwt-b', expiresAt: '2026-10-10T12:00:00Z' });

    render(
      <Provider store={appStore}>
        <MemoryRouter>
          <AppShell>
            <h1>Content</h1>
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );
    fireEvent.change(document.querySelector('.cf-language select') as HTMLSelectElement, { target: { value: 'ru' } });
    expect(await screen.findByRole('button', { name: 'Сохранить этот язык ещё раз' })).toBeTruthy();

    await act(async () => {
      await appStore.dispatch(logout());
    });
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Сохранить этот язык ещё раз' })).toBeNull());
    await act(async () => {
      await appStore.dispatch(login('bota@example.test', 'password-b'));
    });
    await waitFor(() => expect(appStore.getState().authentication.account.id).toBe(accountB.id));

    fireEvent.change(document.querySelector('.cf-language select') as HTMLSelectElement, { target: { value: 'en' } });
    expect(await screen.findByText('Profile language saved.')).toBeTruthy();
    expect(update).toHaveBeenCalledTimes(2);
    expect(tokensAtWrite).toEqual(['jwt-a', 'jwt-b']);
    expect(update.mock.calls[1][0]).toEqual({
      firstName: accountB.firstName,
      lastName: accountB.lastName,
      email: accountB.email,
      preferredLocale: 'en',
      expectedVersion: accountB.version,
    });
  });

  it('clears locale saving state on logout when the old PUT resolves late', async () => {
    const appStore = store();
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-a');
    const pendingWrite = deferred<typeof account>();
    const accountB = {
      ...account,
      id: 2,
      firstName: 'Bota',
      lastName: 'Bermek',
      email: 'bota@example.test',
      preferredLocale: 'kk' as const,
      version: 8,
    };
    vi.spyOn(campusApi, 'updateAccount').mockReturnValueOnce(pendingWrite.promise);
    vi.spyOn(campusApi, 'account').mockResolvedValue(accountB);
    vi.spyOn(axios, 'get').mockResolvedValue({ data: accountB });
    vi.spyOn(campusApi, 'logout').mockResolvedValue(undefined);
    vi.spyOn(campusApi, 'login').mockResolvedValue({ token: 'jwt-b', expiresAt: '2026-10-10T12:00:00Z' });

    render(
      <Provider store={appStore}>
        <MemoryRouter>
          <AppShell>
            <h1>Content</h1>
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );
    const languageSelect = document.querySelector('.cf-language select') as HTMLSelectElement;
    fireEvent.change(languageSelect, { target: { value: 'ru' } });
    await waitFor(() => expect(campusApi.updateAccount).toHaveBeenCalledTimes(1));
    expect(languageSelect.disabled).toBe(true);

    await act(async () => {
      await appStore.dispatch(logout());
    });
    await waitFor(() => expect(languageSelect.disabled).toBe(false));
    await act(async () => {
      await appStore.dispatch(login('bota@example.test', 'password-b'));
    });
    await waitFor(() => expect(appStore.getState().authentication.account.id).toBe(accountB.id));

    await act(async () => {
      pendingWrite.resolve({ ...account, preferredLocale: 'ru', version: 4 });
      await pendingWrite.promise;
    });
    expect(languageSelect.disabled).toBe(false);
    expect(appStore.getState().locale.currentLocale).toBe('kk');
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBe('jwt-b');
    expect(screen.queryByText('Profile language saved.')).toBeNull();
  });

  it('requires a successful reconciliation read before another locale write', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-test');
    const pendingRead = deferred<typeof account>();
    const currentAccount = { ...account, preferredLocale: 'kk' as const, version: 4 };
    const update = vi
      .spyOn(campusApi, 'updateAccount')
      .mockRejectedValueOnce(new Error('write outcome unknown'))
      .mockResolvedValueOnce({ ...currentAccount, preferredLocale: 'en', version: 5 });
    const read = vi.spyOn(campusApi, 'account').mockReturnValueOnce(pendingRead.promise).mockResolvedValueOnce(currentAccount);
    render(
      <Provider store={store()}>
        <MemoryRouter>
          <AppShell>
            <h1>Content</h1>
          </AppShell>
        </MemoryRouter>
      </Provider>,
    );

    const languageSelect = document.querySelector('.cf-language select') as HTMLSelectElement;
    fireEvent.change(languageSelect, { target: { value: 'ru' } });
    await waitFor(() => {
      expect(update).toHaveBeenCalledTimes(1);
      expect(read).toHaveBeenCalledTimes(1);
    });
    await act(async () => {
      pendingRead.reject(new Error('reconciliation read failed'));
      await pendingRead.promise.catch(() => undefined);
    });
    expect(await screen.findByRole('button', { name: 'Загрузить актуальные данные' })).toBeTruthy();
    expect(languageSelect.disabled).toBe(true);

    fireEvent.change(languageSelect, { target: { value: 'en' } });
    expect(update).toHaveBeenCalledTimes(1);
    expect(languageSelect.value).toBe('ru');

    fireEvent.click(screen.getByRole('button', { name: 'Загрузить актуальные данные' }));
    await waitFor(() => {
      expect(read).toHaveBeenCalledTimes(2);
      expect(languageSelect.disabled).toBe(false);
    });
    fireEvent.change(languageSelect, { target: { value: 'en' } });
    expect(await screen.findByText('Profile language saved.')).toBeTruthy();
    expect(update).toHaveBeenCalledTimes(2);
    expect(update.mock.calls[1][0]).toEqual({
      firstName: currentAccount.firstName,
      lastName: currentAccount.lastName,
      email: currentAccount.email,
      preferredLocale: 'en',
      expectedVersion: currentAccount.version,
    });
  });
});
