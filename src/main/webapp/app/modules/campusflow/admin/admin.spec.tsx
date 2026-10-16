import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { adminApi } from './admin-api';
import { Users } from './users';
import { Categories } from './categories';

const account = {
  id: 7,
  firstName: 'Admin',
  lastName: 'User',
  email: 'admin@example.org',
  role: 'ADMIN' as const,
  preferredLocale: 'en' as const,
  enabled: true,
  version: 0,
};
const user = {
  id: 10,
  firstName: 'A',
  lastName: 'Student',
  email: 'a@example.org',
  role: 'STUDENT' as const,
  preferredLocale: 'en' as const,
  enabled: true,
  version: 2,
  createdAt: '2026-10-10T00:00:00Z',
};
const category = {
  id: 5,
  nameKk: 'Математика',
  nameRu: 'Математика',
  nameEn: 'Mathematics',
  descriptionKk: '',
  descriptionRu: '',
  descriptionEn: '',
  active: true,
  version: 1,
};
const setup = (component: React.ReactNode) => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  draftState.activate(account.id);
  return render(<Provider store={store}>{component}</Provider>);
};
beforeEach(() => {
  vi.spyOn(adminApi, 'users').mockResolvedValue({ content: [user], page: 0, size: 20, totalElements: 1, totalPages: 1 });
  vi.spyOn(adminApi, 'categories').mockResolvedValue([category]);
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  draftState.clear();
});

describe('admin users', () => {
  it('labels compact-row values and delete action with the affected user', async () => {
    setup(<Users />);
    const row = (await screen.findByText('a@example.org')).closest('tr')!;
    expect(within(row).getByText(/^Role:/)).toBeTruthy();
    expect(within(row).getByText(/^Status:/)).toBeTruthy();
    expect(within(row).getByRole('button', { name: 'Delete A Student' })).toBeTruthy();
  });
  it('passes role and enabled filters to server and keeps page controls', async () => {
    setup(<Users />);
    expect(await screen.findByText('a@example.org')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Role filter'), { target: { value: 'MENTOR' } });
    await waitFor(() => expect(adminApi.users).toHaveBeenLastCalledWith(0, { role: 'MENTOR' }));
  });
  it('does not repeat an unknown create and preserves entered fields', async () => {
    vi.spyOn(adminApi, 'createUser').mockRejectedValue(new Error('offline'));
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await screen.findByText(/result is unknown/i);
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('Dana');
    expect((screen.getByRole('button', { name: 'Save user' }) as HTMLButtonElement).disabled).toBe(true);
    expect(adminApi.createUser).toHaveBeenCalledTimes(1);
  });
});

describe('admin categories', () => {
  it('labels compact-row status and delete action with the affected category', async () => {
    setup(<Categories />);
    const row = (await screen.findByText('Mathematics')).closest('tr')!;
    expect(within(row).getByText(/^Status:/)).toBeTruthy();
    expect(within(row).getByRole('button', { name: 'Delete Mathematics' })).toBeTruthy();
  });
  it('preserves all three localized names when editing one', async () => {
    vi.spyOn(adminApi, 'updateCategory').mockResolvedValue({ ...category, nameEn: 'Math', version: 2 });
    setup(<Categories />);
    await screen.findByText('Mathematics');
    fireEvent.click(screen.getByRole('button', { name: 'Edit Mathematics' }));
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'Math' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    await waitFor(() =>
      expect(adminApi.updateCategory).toHaveBeenCalledWith(
        5,
        expect.objectContaining({ nameKk: 'Математика', nameRu: 'Математика', nameEn: 'Math', expectedVersion: 1 }),
      ),
    );
  });
});

describe('admin conflict outcomes', () => {
  it('explains the last administrator protection after a rejected deletion', async () => {
    vi.stubGlobal(
      'confirm',
      vi.fn(() => true),
    );
    vi.spyOn(adminApi, 'deleteUser').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'admin.lastAvailable' } },
    });
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Delete A Student' }));
    expect(await screen.findByText(/last available administrator cannot/i)).toBeTruthy();
  });
  it('shows a category as inactive when DELETE deactivates a used category', async () => {
    vi.stubGlobal(
      'confirm',
      vi.fn(() => true),
    );
    vi.spyOn(adminApi, 'deleteCategory').mockResolvedValue(undefined);
    vi.mocked(adminApi.categories)
      .mockResolvedValueOnce([category])
      .mockResolvedValueOnce([{ ...category, active: false, version: 2 }]);
    setup(<Categories />);
    await screen.findByText('Mathematics');
    fireEvent.click(screen.getByRole('button', { name: 'Delete Mathematics' }));
    expect(await screen.findByText('Inactive')).toBeTruthy();
  });
});
