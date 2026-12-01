import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { AxiosError } from 'axios';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type {
  AccountDTO,
  GlobalRole,
  Locale,
  PageShowcaseProjectDTO,
  ShowcaseManagementDTO,
  ShowcaseProjectDTO,
} from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { safeDemoUrl, showcaseApi } from './showcase-api';
import { showcaseCopyKeys, showcaseCopyLocales } from './showcase-copy';
import { ShowcaseDetailPage, ShowcaseListPage } from './showcase-pages';
import { ShowcasePanel } from './showcase-panel';

const account: AccountDTO = {
  id: 4,
  firstName: 'Dana',
  lastName: 'Mentor',
  email: 'dana@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};

const project = (overrides: Partial<ShowcaseProjectDTO> = {}): ShowcaseProjectDTO => ({
  projectId: 7,
  title: 'Campus Map',
  publicSummary: 'An accessible indoor map.',
  category: { id: 2, nameKk: 'Қосымша', nameRu: 'Приложение', nameEn: 'Application' },
  teamName: 'Navigators',
  members: ['Aliya Leader', 'Timur Member'],
  mentorName: 'Dana Mentor',
  completedOn: '2026-11-20',
  externalDemoUrl: 'https://demo.example.kz/map',
  ...overrides,
});

const page = (content: ShowcaseProjectDTO[], totalPages = 1): PageShowcaseProjectDTO => ({
  content,
  page: 0,
  size: 12,
  totalElements: content.length,
  totalPages,
});

const store = (currentLocale: Locale = 'en', role?: GlobalRole) =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: Boolean(role), sessionHasBeenFetched: true, account: { ...account, role } },
      locale: { currentLocale, loadedKeys: [], lastChange: 0 },
    },
  });

const renderRoutes = (path: string, currentLocale: Locale = 'en') =>
  render(
    <Provider store={store(currentLocale)}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="showcase" element={<ShowcaseListPage />} />
          <Route path="showcase/:id" element={<ShowcaseDetailPage />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );

const httpError = (status: number, data: unknown = {}) => {
  const error = new AxiosError('failed');
  error.response = { status, data, statusText: '', headers: {}, config: {} as never };
  return error;
};

afterEach(() => vi.restoreAllMocks());

describe('safeDemoUrl', () => {
  it('only allows plain absolute https links', () => {
    expect(safeDemoUrl('https://demo.example.kz/a?x=1')).toBe('https://demo.example.kz/a?x=1');
    for (const bad of [
      'javascript:alert(1)',
      'JAVASCRIPT:alert(1)',
      'data:text/html;base64,AAAA',
      'http://example.com',
      'https://user:pw@example.com',
      '//example.com',
      'https://',
      '',
      undefined,
      null,
    ]) {
      expect(safeDemoUrl(bad as string | undefined)).toBeUndefined();
    }
  });
});

describe('showcase copy', () => {
  it('has complete non-empty kk/ru/en dictionaries with identical placeholders', () => {
    const copies = showcaseCopyLocales();
    for (const key of showcaseCopyKeys()) {
      for (const lang of ['kk', 'ru', 'en'] as Locale[]) expect(copies[lang][key].trim().length).toBeGreaterThan(0);
      const placeholders = (text: string) => (text.match(/\{\w+\}/g) ?? []).sort().join();
      expect(placeholders(copies.kk[key])).toBe(placeholders(copies.en[key]));
      expect(placeholders(copies.ru[key])).toBe(placeholders(copies.en[key]));
    }
  });
});

describe('public showcase list', () => {
  it('shows published cards without sign-in and localizes the category', async () => {
    vi.spyOn(showcaseApi, 'categories').mockResolvedValue([project().category]);
    const list = vi.spyOn(showcaseApi, 'list').mockResolvedValue(page([project()]));
    renderRoutes('/showcase', 'ru');
    expect(await screen.findByRole('link', { name: 'Campus Map' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Витрина лучших проектов' })).toBeTruthy();
    expect(screen.getAllByText('Приложение').length).toBeGreaterThan(0);
    expect(list).toHaveBeenCalledWith({ page: 0, categoryId: undefined, q: '' }, expect.any(AbortSignal));
  });

  it('applies the search and category filters through the query string', async () => {
    vi.spyOn(showcaseApi, 'categories').mockResolvedValue([project().category]);
    const list = vi.spyOn(showcaseApi, 'list').mockResolvedValue(page([project()]));
    renderRoutes('/showcase');
    await screen.findByRole('link', { name: 'Campus Map' });
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'map' } });
    fireEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith({ page: 0, categoryId: undefined, q: 'map' }, expect.any(AbortSignal)));
    fireEvent.change(screen.getByRole('combobox'), { target: { value: '2' } });
    await waitFor(() => expect(list).toHaveBeenLastCalledWith({ page: 0, categoryId: 2, q: 'map' }, expect.any(AbortSignal)));
  });

  it('paginates, shows the empty state and retries after an error', async () => {
    vi.spyOn(showcaseApi, 'categories').mockResolvedValue([]);
    const list = vi
      .spyOn(showcaseApi, 'list')
      .mockRejectedValueOnce(httpError(500))
      .mockResolvedValueOnce(page([project()], 3))
      .mockResolvedValue(page([], 0));
    renderRoutes('/showcase');
    expect(await screen.findByRole('alert')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByText('Page 1 of 3')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Previous' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => expect(list).toHaveBeenLastCalledWith({ page: 1, categoryId: undefined, q: '' }, expect.any(AbortSignal)));
    expect(await screen.findByText('No published projects match your filters yet.')).toBeTruthy();
  });
});

describe('public showcase detail', () => {
  it('renders the public card and an external link that opens safely', async () => {
    vi.spyOn(showcaseApi, 'detail').mockResolvedValue(project());
    renderRoutes('/showcase/7');
    expect(await screen.findByRole('heading', { name: 'Campus Map' })).toBeTruthy();
    expect(screen.getByText('Aliya Leader')).toBeTruthy();
    const link = screen.getByRole('link', { name: 'Open demo' });
    expect(link.getAttribute('href')).toBe('https://demo.example.kz/map');
    expect(link.getAttribute('rel')).toContain('noopener');
    expect(link.getAttribute('target')).toBe('_blank');
  });

  it('never renders a javascript: or data: demo link even if the server sent one', async () => {
    vi.spyOn(showcaseApi, 'detail').mockResolvedValue(project({ externalDemoUrl: 'javascript:alert(document.cookie)' }));
    const { container } = renderRoutes('/showcase/7');
    await screen.findByRole('heading', { name: 'Campus Map' });
    expect(screen.queryByRole('link', { name: 'Open demo' })).toBeNull();
    expect(container.innerHTML).not.toContain('javascript:');
  });

  it('shows a neutral not-found message for hidden, unknown or malformed ids', async () => {
    vi.spyOn(showcaseApi, 'detail').mockRejectedValue(httpError(404));
    renderRoutes('/showcase/99', 'kk');
    expect(await screen.findByText('Бұл жоба витринада қолжетімсіз.')).toBeTruthy();
    const spy = vi.spyOn(showcaseApi, 'detail');
    spy.mockClear();
    renderRoutes('/showcase/abc');
    expect((await screen.findAllByText('This project is not available on the showcase.')).length).toBeGreaterThan(0);
    expect(spy).not.toHaveBeenCalled();
  });
});

const management = (overrides: Partial<ShowcaseManagementDTO> = {}): ShowcaseManagementDTO => ({
  projectId: 12,
  projectCompleted: true,
  canRecommend: false,
  canConsent: false,
  canPublish: false,
  canHide: false,
  ...overrides,
});

const renderPanel = (role: GlobalRole, isLeader = false, status: 'COMPLETED' | 'REVIEW' = 'COMPLETED') =>
  render(
    <Provider store={store('en', role)}>
      <MemoryRouter>
        <ShowcasePanel projectId={12} status={status} role={role} isLeader={isLeader} />
      </MemoryRouter>
    </Provider>,
  );

describe('ShowcasePanel', () => {
  it('does not fetch or render for non-completed projects and plain members', () => {
    const spy = vi.spyOn(showcaseApi, 'management');
    expect(renderPanel('MENTOR', false, 'REVIEW').container.firstChild).toBeNull();
    expect(renderPanel('STUDENT', false).container.firstChild).toBeNull();
    expect(spy).not.toHaveBeenCalled();
  });

  it('lets the mentor recommend with a validated summary and demo link', async () => {
    vi.spyOn(showcaseApi, 'management').mockResolvedValue(management({ canRecommend: true }));
    const recommend = vi
      .spyOn(showcaseApi, 'recommend')
      .mockResolvedValue(management({ state: 'RECOMMENDED', publicSummary: 'Great', version: 0 }));
    renderPanel('MENTOR');
    const button = (await screen.findByRole('button', { name: 'Recommend for showcase' })) as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    fireEvent.change(screen.getByLabelText(/Public summary/), { target: { value: 'Great' } });
    fireEvent.change(screen.getByLabelText(/Demo link/), { target: { value: 'http://insecure.example' } });
    expect(await screen.findByText('The demo link must start with https://')).toBeTruthy();
    expect(button.disabled).toBe(true);
    fireEvent.change(screen.getByLabelText(/Demo link/), { target: { value: 'https://demo.example.kz' } });
    fireEvent.click(button);
    await waitFor(() =>
      expect(recommend).toHaveBeenCalledWith(12, {
        publicSummary: 'Great',
        externalDemoUrl: 'https://demo.example.kz',
        expectedVersion: undefined,
      }),
    );
    expect((await screen.findByTestId('showcase-state')).textContent).toBe('Recommended, waiting for publication');
  });

  it('lets the leader consent with the current version', async () => {
    vi.spyOn(showcaseApi, 'management').mockResolvedValue(
      management({ state: 'RECOMMENDED', publicSummary: 'Draft', version: 3, canConsent: true }),
    );
    const consent = vi
      .spyOn(showcaseApi, 'consent')
      .mockResolvedValue(
        management({ state: 'RECOMMENDED', publicSummary: 'Final', version: 4, leaderConsentedAt: '2026-12-01T00:00:00Z' }),
      );
    renderPanel('STUDENT', true);
    fireEvent.change(await screen.findByLabelText(/Public summary/), { target: { value: 'Final' } });
    fireEvent.click(screen.getByRole('button', { name: 'Give consent and save summary' }));
    await waitFor(() =>
      expect(consent).toHaveBeenCalledWith(12, { publicSummary: 'Final', externalDemoUrl: undefined, expectedVersion: 3 }),
    );
    expect(await screen.findByText(/Leader consent received/)).toBeTruthy();
  });

  it('lets the admin publish and hide, and reports version conflicts', async () => {
    vi.spyOn(showcaseApi, 'management').mockResolvedValue(
      management({ state: 'RECOMMENDED', version: 5, leaderConsentedAt: '2026-12-01T00:00:00Z', canPublish: true, canHide: true }),
    );
    const publish = vi.spyOn(showcaseApi, 'publish').mockResolvedValueOnce(management({ state: 'PUBLISHED', version: 6, canHide: true }));
    const hide = vi.spyOn(showcaseApi, 'hide').mockRejectedValueOnce(httpError(409));
    renderPanel('ADMIN');
    fireEvent.click(await screen.findByRole('button', { name: 'Publish' }));
    await waitFor(() => expect(publish).toHaveBeenCalledWith(12, 5));
    expect((await screen.findByTestId('showcase-state')).textContent).toBe('Published');
    expect(screen.getByRole('link', { name: 'View public card' }).getAttribute('href')).toBe('/showcase/12');
    fireEvent.click(screen.getByRole('button', { name: 'Remove from showcase' }));
    expect(await screen.findByText(/The state has changed/)).toBeTruthy();
    expect(hide).toHaveBeenCalledWith(12, 6);
  });

  it('renders nothing when the server hides the project from this viewer', async () => {
    vi.spyOn(showcaseApi, 'management').mockRejectedValue(httpError(404));
    const { container } = renderPanel('MENTOR');
    await waitFor(() => expect(showcaseApi.management).toHaveBeenCalled());
    await waitFor(() => expect(container.firstChild).toBeNull());
  });
});
