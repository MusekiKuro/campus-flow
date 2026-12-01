import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import axios from 'axios';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { invitationApi } from '../admin/invitation-api';
import { campusApi } from '../shared/api-client';
import { AppShell } from '../shell/app-shell';
import { Login } from './login';
import { Register } from './register';

const makeStore = (authenticationState = initialState, language: 'en' | 'ru' | 'kk' = 'en') =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: authenticationState,
      locale: { currentLocale: language, loadedKeys: [], lastChange: 0 },
    },
  });

const renderAccountForm = (form: React.ReactNode) =>
  render(
    <Provider store={makeStore()}>
      <MemoryRouter>{form}</MemoryRouter>
    </Provider>,
  );

afterEach(() => vi.restoreAllMocks());

const INVITE_TOKEN = 'T'.repeat(43);
const renderInvitedRegister = async (language: 'en' | 'ru' | 'kk' = 'en', shell = false) => {
  vi.spyOn(invitationApi, 'preview').mockResolvedValue({ email: 'user@example.test', role: 'STUDENT', preferredLocale: language });
  const form = shell ? (
    <AppShell>
      <Register />
    </AppShell>
  ) : (
    <Register />
  );
  render(
    <Provider store={makeStore(initialState, language)}>
      <MemoryRouter initialEntries={[`/register?invite=${INVITE_TOKEN}`]}>{form}</MemoryRouter>
    </Provider>,
  );
  await waitFor(() => expect((document.getElementById('cf-invited-email') as HTMLInputElement | null)?.value).toBe('user@example.test'));
};

describe('CampusFlow account form component fixtures', () => {
  it.each([
    ['ru', 'Слишком много попыток. Подождите и попробуйте снова.'],
    ['kk', 'Әрекет саны тым көп. Күтіп, қайтадан көріңіз.'],
  ] as const)('shows the registration rate-limit explanation in %s', async (language, explanation) => {
    vi.spyOn(campusApi, 'register').mockRejectedValue({ isAxiosError: true, response: { status: 429 } });
    await renderInvitedRegister(language);
    const inputs = screen.getAllByRole('textbox');
    fireEvent.change(inputs[0], { target: { value: 'Aliya' } });
    fireEvent.change(inputs[1], { target: { value: 'Nur' } });
    const passwords = document.querySelectorAll<HTMLInputElement>('input[type="password"]');
    fireEvent.change(passwords[0], { target: { value: 'abcd' } });
    fireEvent.change(passwords[1], { target: { value: 'abcd' } });
    fireEvent.submit(passwords[1].closest('form')!);
    expect((await screen.findByRole('alert')).textContent).toBe(explanation);
  });
  it('explains the login rate limit without blaming credentials', async () => {
    vi.spyOn(axios, 'post').mockRejectedValue({ isAxiosError: true, response: { status: 429 } });
    renderAccountForm(<Login />);
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'user@example.test' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Too many attempts. Please wait and try again.');
  });

  it('explains the registration rate limit and preserves the entered form', async () => {
    vi.spyOn(campusApi, 'register').mockRejectedValue({ isAxiosError: true, response: { status: 429 } });
    await renderInvitedRegister();
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Aliya' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Nur' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'abcd' } });
    fireEvent.change(screen.getByLabelText('Confirm password'), { target: { value: 'abcd' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Too many attempts. Please wait and try again.');
    expect((screen.getByLabelText('First name') as HTMLInputElement).value).toBe('Aliya');
  });
  it('lets the user show and hide the login password', () => {
    renderAccountForm(<Login />);
    const password = screen.getByLabelText('Password') as HTMLInputElement;
    expect(password.type).toBe('password');
    fireEvent.click(screen.getByRole('button', { name: 'Show password' }));
    expect(password.type).toBe('text');
    fireEvent.click(screen.getByRole('button', { name: 'Hide password' }));
    expect(password.type).toBe('password');
  });

  it('localizes required login input and associates the error with its field', async () => {
    const post = vi.spyOn(axios, 'post');
    renderAccountForm(<Login />);
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect((await screen.findByRole('alert')).textContent).toBe('This field is required.');
    expect(screen.getByLabelText('Email').getAttribute('aria-describedby')).toBe('cf-login-error');
    expect(post).not.toHaveBeenCalled();
  });

  it('tells the user when an earlier session expired', () => {
    render(
      <Provider store={makeStore({ ...initialState, redirectMessage: 'login.error.unauthorized' })}>
        <MemoryRouter>
          <Login />
        </MemoryRouter>
      </Provider>,
    );
    expect(screen.getByRole('status').textContent).toBe('Your session has expired. Sign in again.');
  });

  it('shows a service error instead of blaming credentials when login is unavailable', async () => {
    vi.spyOn(axios, 'post').mockRejectedValue({ isAxiosError: true, response: { status: 503 } });
    renderAccountForm(<Login />);
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'user@example.test' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect((await screen.findByRole('alert')).textContent).toBe('The sign-in service is unavailable. Try again.');
    expect(screen.queryByText('Email or password is incorrect.')).toBeNull();
  });

  it('uses the credential message only for an authentication rejection', async () => {
    vi.spyOn(axios, 'post').mockRejectedValue({ isAxiosError: true, response: { status: 401 } });
    renderAccountForm(<Login />);
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'user@example.test' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Email or password is incorrect.');
  });

  it('does not submit registration when password confirmation differs', async () => {
    const register = vi.spyOn(campusApi, 'register');
    await renderInvitedRegister();
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Aliya' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Nur' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'abcd' } });
    fireEvent.change(screen.getByLabelText('Confirm password'), { target: { value: 'abce' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Passwords do not match.');
    expect(register).not.toHaveBeenCalled();
  });

  it('localizes a missing registration field and connects its error to that field', async () => {
    const register = vi.spyOn(campusApi, 'register');
    await renderInvitedRegister();
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));
    expect((await screen.findByRole('alert')).textContent).toBe('This field is required.');
    expect(screen.getByLabelText('First name').getAttribute('aria-describedby')).toBe('cf-registration-error');
    expect(register).not.toHaveBeenCalled();
  });

  it('sends the confirmed password unchanged and reports successful registration', async () => {
    const register = vi.spyOn(campusApi, 'register').mockResolvedValue({
      id: 4,
      firstName: 'Aliya',
      lastName: 'Nur',
      email: 'user@example.test',
      role: 'STUDENT',
      preferredLocale: 'en',
      enabled: true,
      version: 0,
    });
    await renderInvitedRegister();
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Aliya' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Nur' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: ' ab ' } });
    fireEvent.change(screen.getByLabelText('Confirm password'), { target: { value: ' ab ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));
    await waitFor(() =>
      expect(register).toHaveBeenCalledWith({
        firstName: 'Aliya',
        lastName: 'Nur',
        inviteToken: INVITE_TOKEN,
        password: ' ab ',
        preferredLocale: 'en',
      }),
    );
    expect((await screen.findByRole('status')).textContent).toContain('Account created. You can sign in.');
  });

  it('keeps registration text and updates validation language when the locale changes', async () => {
    await renderInvitedRegister('en', true);
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Aliya' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Nur' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'abc' } });
    fireEvent.change(screen.getByLabelText('Confirm password'), { target: { value: 'abc' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));
    expect((await screen.findByRole('alert')).textContent).toBe('Use 4–100 characters and at most 72 UTF-8 bytes.');
    fireEvent.change(screen.getByRole('combobox', { name: 'Language' }), { target: { value: 'ru' } });
    await waitFor(() => expect(screen.getByRole('alert').textContent).toBe('Используйте 4–100 символов и не более 72 байт UTF-8.'));
    expect((screen.getByLabelText('Имя') as HTMLInputElement).value).toBe('Aliya');
  });
  it('shows invitation-only guidance with a sign-in link when no token is present', () => {
    const preview = vi.spyOn(invitationApi, 'preview');
    renderAccountForm(<Register />);
    expect(screen.getByRole('status').textContent).toContain('Registration is by invitation only. Contact your administrator.');
    expect(screen.getByRole('link', { name: 'Sign in' }).getAttribute('href')).toBe('/login');
    expect(screen.queryByLabelText('First name')).toBeNull();
    expect(preview).not.toHaveBeenCalled();
  });

  it('shows one generic message for an invalid, expired or used invitation', async () => {
    vi.spyOn(invitationApi, 'preview').mockRejectedValue({
      isAxiosError: true,
      response: { status: 404, data: { code: 'invitation.invalid' } },
    });
    render(
      <Provider store={makeStore()}>
        <MemoryRouter initialEntries={[`/register?invite=${INVITE_TOKEN}`]}>
          <Register />
        </MemoryRouter>
      </Provider>,
    );
    expect((await screen.findByRole('alert')).textContent).toContain('The invitation is invalid, expired or already used.');
    expect(screen.queryByLabelText('First name')).toBeNull();
  });

  it('treats a rejected token on submit as an invalid invitation', async () => {
    vi.spyOn(campusApi, 'register').mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    await renderInvitedRegister();
    expect((screen.getByLabelText('Email from your invitation') as HTMLInputElement).readOnly).toBe(true);
    fireEvent.change(screen.getByLabelText('First name'), { target: { value: 'Aliya' } });
    fireEvent.change(screen.getByLabelText('Last name'), { target: { value: 'Nur' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'abcd' } });
    fireEvent.change(screen.getByLabelText('Confirm password'), { target: { value: 'abcd' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));
    expect((await screen.findByRole('alert')).textContent).toContain('The invitation is invalid, expired or already used.');
  });

  it('no longer invites unauthenticated visitors to self-register from the sign-in page', () => {
    renderAccountForm(<Login />);
    expect(screen.queryByRole('link', { name: 'Create account' })).toBeNull();
    expect(screen.getByText('Registration is by invitation only. Contact your administrator.')).toBeTruthy();
  });
});
