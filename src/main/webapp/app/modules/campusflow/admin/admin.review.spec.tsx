import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { configureStore } from '@reduxjs/toolkit';
import { Provider } from 'react-redux';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { adminApi } from './admin-api';
import { Users } from './users';
import { Categories } from './categories';

const admin = {
  id: 7,
  firstName: 'Admin',
  lastName: 'User',
  email: 'admin@example.org',
  role: 'ADMIN' as const,
  preferredLocale: 'en' as const,
  enabled: true,
  version: 0,
};
const userA = {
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
const userB = { ...userA, id: 11, firstName: 'B', email: 'b@example.org', version: 4 };
const catA = {
  id: 5,
  nameKk: 'А',
  nameRu: 'А',
  nameEn: 'Alpha',
  descriptionKk: '',
  descriptionRu: '',
  descriptionEn: '',
  active: true,
  version: 2,
};
const catB = { ...catA, id: 6, nameKk: 'Б', nameRu: 'Б', nameEn: 'Beta', version: 4 };
const deferred = <T,>() => {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
};
const axiosError = (status: number, data: unknown = {}) => ({ isAxiosError: true, response: { status, data } });
const setup = (component: React.ReactNode, language: 'en' | 'ru' | 'kk' = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account: admin },
      locale: { currentLocale: language, loadedKeys: [], lastChange: 0 },
    },
  });
  draftState.activate(admin.id);
  return render(<Provider store={store}>{component}</Provider>);
};
beforeEach(() => {
  vi.spyOn(adminApi, 'users').mockResolvedValue({ content: [userA, userB], page: 0, size: 20, totalElements: 2, totalPages: 1 });
  vi.spyOn(adminApi, 'categories').mockResolvedValue([catA, catB]);
});
afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
});

describe('review regressions: version and editor identity', () => {
  it('requires an explicit choice before saving a cached user draft with a newer row version', async () => {
    setup(<Users />);
    await screen.findByText('a@example.org');
    draftState.set(admin.id, 'admin-user', '10', { ...userA, firstName: 'Draft', expectedVersion: 1 });
    const put = vi.spyOn(adminApi, 'updateUser').mockResolvedValue({ ...userA, firstName: 'Draft', version: 3 });
    fireEvent.click(screen.getByRole('button', { name: 'Edit A Student' }));
    expect((screen.getByRole('button', { name: 'Save user' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Keep my edits with current version' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await waitFor(() => expect(put).toHaveBeenCalledWith(10, expect.objectContaining({ firstName: 'Draft', expectedVersion: 2 })));
  });
  it('keeps a user version conflict locked while fields change after reload', async () => {
    const put = vi
      .spyOn(adminApi, 'updateUser')
      .mockRejectedValueOnce(axiosError(409, { code: 'version.conflict' }))
      .mockResolvedValue({ ...userA, firstName: 'Edited', version: 4 });
    vi.spyOn(adminApi, 'user').mockResolvedValue({ ...userA, version: 3 });
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Edit A Student' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Edited' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reload current data' }));
    await screen.findByText('Current server values');
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Changed' } });
    expect((screen.getByRole('button', { name: 'Save user' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Keep my edits with current version' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await waitFor(() => expect(put).toHaveBeenLastCalledWith(10, expect.objectContaining({ expectedVersion: 3, lastName: 'Changed' })));
  });
  it('ignores a late user A reconciliation after switching the editor to B', async () => {
    const pending = deferred<typeof userA>();
    vi.spyOn(adminApi, 'user').mockReturnValue(pending.promise);
    const put = vi.spyOn(adminApi, 'updateUser').mockRejectedValueOnce(axiosError(409, { code: 'version.conflict' }));
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Edit A Student' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Edited A' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reload current data' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit B Student' }));
    await act(async () => {
      pending.resolve({ ...userA, version: 3 });
      await pending.promise;
    });
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('B');
    expect(screen.queryByText('Current server values')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await waitFor(() => expect(put).toHaveBeenLastCalledWith(11, expect.objectContaining({ firstName: 'B', expectedVersion: 4 })));
  });
  it('requires a choice for a cached category draft and ignores late A reconciliation after B opens', async () => {
    setup(<Categories />);
    await screen.findByText('Alpha');
    draftState.set(admin.id, 'admin-category', '5', { ...catA, nameEn: 'Draft', expectedVersion: 1 });
    const pending = deferred<typeof catA>();
    vi.spyOn(adminApi, 'category').mockReturnValue(pending.promise);
    vi.spyOn(adminApi, 'updateCategory').mockRejectedValueOnce(axiosError(409, { code: 'version.conflict' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit Alpha' }));
    expect((screen.getByRole('button', { name: 'Save category' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Keep my edits with current version' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reload current data' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit Beta' }));
    await act(async () => {
      pending.resolve({ ...catA, version: 3 });
      await pending.promise;
    });
    expect((screen.getByLabelText('Name in English') as HTMLInputElement).value).toBe('Beta');
    expect(screen.queryByText('Current server values')).toBeNull();
  });
});

describe('review regressions: create uncertainty and validation', () => {
  it('does not repeat an unknown user POST after Cancel and Create; password never enters draft storage', async () => {
    const post = vi.spyOn(adminApi, 'createUser').mockRejectedValue(new Error('offline'));
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    expect(JSON.stringify(draftState.get(admin.id, 'admin-user', 'new'))).not.toContain('secret');
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await screen.findByText(/result is unknown/i);
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    expect((screen.getByLabelText(/Password/) as HTMLInputElement).value).toBe('');
    expect((screen.getByRole('button', { name: 'Save user' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    expect(post).toHaveBeenCalledTimes(1);
  });
  it('does not repeat an unknown category POST after Cancel and Create', async () => {
    const post = vi.spyOn(adminApi, 'createCategory').mockRejectedValue(new Error('offline'));
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Новая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'New' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    await screen.findByText(/result is unknown/i);
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    expect((screen.getByRole('button', { name: 'Save category' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    expect(post).toHaveBeenCalledTimes(1);
  });
  it('puts a canonical 400 user email error by the field and keeps nonsecret input', async () => {
    vi.spyOn(adminApi, 'createUser').mockRejectedValue(
      axiosError(400, { code: 'request.validation', fieldErrors: [{ field: 'email', code: 'Email' }] }),
    );
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    expect(await screen.findByText('Enter a valid email address.')).toBeTruthy();
    expect(screen.getByLabelText('Email').getAttribute('aria-invalid')).toBe('true');
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('Dana');
  });
  it('puts a canonical 400 category Size error by the field and keeps names', async () => {
    vi.spyOn(adminApi, 'createCategory').mockRejectedValue(
      axiosError(400, { code: 'request.validation', fieldErrors: [{ field: 'nameEn', code: 'Size' }] }),
    );
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Новая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'New' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    expect(await screen.findByText('This value is too long.')).toBeTruthy();
    expect(screen.getByLabelText('Name in English').getAttribute('aria-invalid')).toBe('true');
    expect((screen.getByLabelText('Name in Kazakh') as HTMLInputElement).value).toBe('Жаңа');
  });
});

describe('review regressions: delayed writes and reopening', () => {
  it('does not let a late user PUT for A close the B editor', async () => {
    const pending = deferred<typeof userA>();
    vi.spyOn(adminApi, 'updateUser').mockReturnValue(pending.promise);
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Edit A Student' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Updated A' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit B Student' }));
    await act(async () => {
      pending.resolve({ ...userA, firstName: 'Updated A', version: 3 });
      await pending.promise;
    });
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('B');
    expect(screen.getByRole('button', { name: 'Save user' })).toBeTruthy();
  });
  it('does not let a late category DELETE for A close the B editor', async () => {
    const pending = deferred<void>();
    vi.stubGlobal(
      'confirm',
      vi.fn(() => true),
    );
    vi.spyOn(adminApi, 'deleteCategory').mockReturnValue(pending.promise);
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Delete Alpha' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit Beta' }));
    await act(async () => {
      pending.resolve();
      await pending.promise;
    });
    expect((screen.getByLabelText('Name in English') as HTMLInputElement).value).toBe('Beta');
    expect(screen.getByRole('button', { name: 'Save category' })).toBeTruthy();
  });
  it('remembers an uncertain user create across unmount and blocks the same email after a distinct start', async () => {
    const post = vi
      .spyOn(adminApi, 'createUser')
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ ...userA, id: 12, email: 'other@example.org' });
    const first = setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await screen.findByText(/result is unknown/i);
    first.unmount();
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    expect((screen.getByRole('button', { name: 'Save user' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Start a different record' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Other' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Person' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    expect(post).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Start a different record' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Other' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Person' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'other@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    await waitFor(() => expect(post).toHaveBeenCalledTimes(2));
  });
  it('keeps a category conflict locked after field change and only rebases after the explicit choice', async () => {
    const put = vi
      .spyOn(adminApi, 'updateCategory')
      .mockRejectedValueOnce(axiosError(409, { code: 'version.conflict' }))
      .mockResolvedValue({ ...catA, nameEn: 'Edited', version: 4 });
    vi.spyOn(adminApi, 'category').mockResolvedValue({ ...catA, version: 3, nameEn: 'Current' });
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Edit Alpha' }));
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'Edited' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Reload current data' }));
    await screen.findByText('Current server values');
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Changed' } });
    expect((screen.getByRole('button', { name: 'Save category' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Keep my edits with current version' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    await waitFor(() => expect(put).toHaveBeenLastCalledWith(5, expect.objectContaining({ expectedVersion: 3, nameRu: 'Changed' })));
  });
});

describe('review regressions: remaining write races', () => {
  it('does not let a late category PUT for A close the B editor', async () => {
    const pending = deferred<typeof catA>();
    vi.spyOn(adminApi, 'updateCategory').mockReturnValue(pending.promise);
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Edit Alpha' }));
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'Updated A' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit Beta' }));
    await act(async () => {
      pending.resolve({ ...catA, nameEn: 'Updated A', version: 3 });
      await pending.promise;
    });
    expect((screen.getByLabelText('Name in English') as HTMLInputElement).value).toBe('Beta');
  });
  it('does not let a late user DELETE for A close the B editor', async () => {
    const pending = deferred<void>();
    vi.stubGlobal(
      'confirm',
      vi.fn(() => true),
    );
    vi.spyOn(adminApi, 'deleteUser').mockReturnValue(pending.promise);
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Delete A Student' }));
    fireEvent.click(screen.getByRole('button', { name: 'Edit B Student' }));
    await act(async () => {
      pending.resolve();
      await pending.promise;
    });
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('B');
  });
  it('remembers an uncertain category create across unmount and permits only a distinct identity', async () => {
    const post = vi
      .spyOn(adminApi, 'createCategory')
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce({ ...catA, id: 9, nameEn: 'Other' });
    const first = setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Новая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'New' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    await screen.findByText(/result is unknown/i);
    first.unmount();
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    expect((screen.getByRole('button', { name: 'Save category' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Start a different record' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Новая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'New' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    expect(post).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Start a different record' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Басқа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Другая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'Other' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    await waitFor(() => expect(post).toHaveBeenCalledTimes(2));
  });
});

describe('review regressions: localized field errors on updates', () => {
  it('links a Kazakh email Size error to the user edit field', async () => {
    vi.spyOn(adminApi, 'updateUser').mockRejectedValue(
      axiosError(400, { code: 'request.validation', fieldErrors: [{ field: 'email', code: 'Size' }] }),
    );
    setup(<Users />, 'kk');
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'A Student өзгерту' }));
    fireEvent.change(screen.getByLabelText('Электрондық пошта'), { target: { value: 'changed@example.org' } });
    fireEvent.click(screen.getByRole('button', { name: 'Пайдаланушыны сақтау' }));
    expect(await screen.findByText('Мән тым ұзын.')).toBeTruthy();
    const input = screen.getByLabelText('Электрондық пошта');
    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(input.getAttribute('aria-describedby')).toBe('cf-admin-user-email-error');
    expect((input as HTMLInputElement).value).toBe('changed@example.org');
  });
  it('links a Russian description Size error to the category edit field', async () => {
    vi.spyOn(adminApi, 'updateCategory').mockRejectedValue(
      axiosError(400, { code: 'request.validation', fieldErrors: [{ field: 'descriptionRu', code: 'Size' }] }),
    );
    setup(<Categories />, 'ru');
    await screen.findByText('А');
    fireEvent.click(screen.getByRole('button', { name: 'Изменить А' }));
    fireEvent.change(screen.getByLabelText('Описание на русском'), { target: { value: 'Текст' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить категорию' }));
    expect(await screen.findByText('Значение слишком длинное.')).toBeTruthy();
    const input = screen.getByLabelText('Описание на русском');
    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(input.getAttribute('aria-describedby')).toBe('cf-admin-category-descriptionRu-error');
    expect((input as HTMLTextAreaElement).value).toBe('Текст');
  });
});

describe('review regressions: unresolved in-flight creation', () => {
  it('does not resolve an uncertain user POST from an obsolete auth identity', async () => {
    const pending = deferred<typeof userA>();
    vi.spyOn(adminApi, 'createUser').mockReturnValue(pending.promise);
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    advanceAuthSessionEpoch();
    await act(async () => {
      pending.reject(axiosError(400, { code: 'request.validation' }));
      try {
        await pending.promise;
      } catch {
        /* expected */
      }
    });
    expect(draftState.get(admin.id, 'admin-user-uncertain', 'new')?.identities).toEqual(['dana@example.org']);
  });
  it('does not resolve an uncertain category POST from an obsolete auth identity', async () => {
    const pending = deferred<typeof catA>();
    vi.spyOn(adminApi, 'createCategory').mockReturnValue(pending.promise);
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Новая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'New' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    advanceAuthSessionEpoch();
    await act(async () => {
      pending.reject(axiosError(400, { code: 'request.validation' }));
      try {
        await pending.promise;
      } catch {
        /* expected */
      }
    });
    expect(draftState.get(admin.id, 'admin-category-uncertain', 'new')?.identities).toEqual(['жаңа\u001fновая\u001fnew']);
  });
  it('keeps a newer user create draft when an older POST succeeds late', async () => {
    const pending = deferred<typeof userA>();
    vi.spyOn(adminApi, 'createUser').mockReturnValue(pending.promise);
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.click(screen.getByRole('button', { name: 'Start a different record' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Bea' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Person' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'bea@example.org' } });
    await act(async () => {
      pending.resolve({ ...userA, id: 12, email: 'dana@example.org' });
      await pending.promise;
    });
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('Bea');
    expect(draftState.get(admin.id, 'admin-user', 'new')?.email).toBe('bea@example.org');
  });
  it('blocks a user create after navigating away while the original POST is still pending', async () => {
    const pending = deferred<typeof userA>();
    vi.spyOn(adminApi, 'createUser').mockReturnValue(pending.promise);
    const first = setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Dana' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Test' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'dana@example.org' } });
    fireEvent.change(screen.getByLabelText(/Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save user' }));
    first.unmount();
    setup(<Users />);
    await screen.findByText('a@example.org');
    fireEvent.click(screen.getByRole('button', { name: 'Create user' }));
    expect((screen.getByRole('button', { name: 'Save user' }) as HTMLButtonElement).disabled).toBe(true);
    await act(async () => {
      pending.reject(new Error('offline'));
      try {
        await pending.promise;
      } catch {
        /* expected */
      }
    });
  });
  it('blocks a category create after navigating away while the original POST is still pending', async () => {
    const pending = deferred<typeof catA>();
    vi.spyOn(adminApi, 'createCategory').mockReturnValue(pending.promise);
    const first = setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    fireEvent.change(screen.getByLabelText('Name in Kazakh'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name in Russian'), { target: { value: 'Новая' } });
    fireEvent.change(screen.getByLabelText('Name in English'), { target: { value: 'New' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save category' }));
    first.unmount();
    setup(<Categories />);
    await screen.findByText('Alpha');
    fireEvent.click(screen.getByRole('button', { name: 'Create category' }));
    expect((screen.getByRole('button', { name: 'Save category' }) as HTMLButtonElement).disabled).toBe(true);
    await act(async () => {
      pending.reject(new Error('offline'));
      try {
        await pending.promise;
      } catch {
        /* expected */
      }
    });
  });
});
