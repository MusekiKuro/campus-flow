import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { InvitationDTO, InvitationIssuedDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { Invitations } from './invitations';
import { invitationApi, parseEmailLines } from './invitation-api';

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
const pending: InvitationDTO = {
  id: 1,
  email: 'new@example.org',
  role: 'STUDENT',
  preferredLocale: 'ru',
  status: 'PENDING',
  expiresAt: '2026-12-08T00:00:00Z',
  createdAt: '2026-12-01T00:00:00Z',
  createdByUserId: 7,
  version: 0,
};
const accepted: InvitationDTO = { ...pending, id: 2, email: 'done@example.org', status: 'ACCEPTED', acceptedAt: '2026-12-02T00:00:00Z' };
const issued = (invitation: InvitationDTO): InvitationIssuedDTO => ({
  invitation,
  inviteUrl: `https://campus.example/register?invite=${'A'.repeat(43)}`,
  emailSent: false,
});
const page = (content: InvitationDTO[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

const setup = (language: 'en' | 'ru' | 'kk' = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account },
      locale: { currentLocale: language, loadedKeys: [], lastChange: 0 },
    },
  });
  draftState.activate(account.id);
  return render(
    <Provider store={store}>
      <Invitations />
    </Provider>,
  );
};

beforeEach(() => {
  vi.spyOn(invitationApi, 'list').mockResolvedValue(page([pending, accepted]));
});
afterEach(() => vi.restoreAllMocks());

describe('Admin invitations page', () => {
  it('parses one address per line and tolerates separators and blanks', () => {
    expect(parseEmailLines(' a@x.org\r\n\nb@x.org, c@x.org;d@x.org \n')).toEqual(['a@x.org', 'b@x.org', 'c@x.org', 'd@x.org']);
  });

  it('lists invitations with localized statuses and only allows valid actions', async () => {
    setup();
    const table = await screen.findByRole('table');
    expect(within(table).getByText('new@example.org')).toBeTruthy();
    expect(within(table).getByText('Pending')).toBeTruthy();
    expect(within(table).getByText('Accepted')).toBeTruthy();
    expect(within(table).getAllByRole('button', { name: 'Resend' })).toHaveLength(1);
    expect(within(table).getAllByRole('button', { name: 'Revoke' })).toHaveLength(1);
    expect(document.body.textContent).not.toContain('register?invite=');
  });

  it('creates a single invitation and shows the one-time link with a copy action', async () => {
    const create = vi.spyOn(invitationApi, 'create').mockResolvedValue(issued(pending));
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    setup();
    await screen.findByRole('table');
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: ' new@example.org ' } });
    fireEvent.change(screen.getByLabelText('Role'), { target: { value: 'MENTOR' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create invitation' }));
    await waitFor(() => expect(create).toHaveBeenCalledWith({ email: 'new@example.org', role: 'MENTOR', preferredLocale: 'en' }));
    const link = (await screen.findAllByDisplayValue(/register\?invite=/))[0] as HTMLInputElement;
    expect(link.readOnly).toBe(true);
    expect(screen.getByText('The email was not sent automatically. Share the link manually.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Copy link' }));
    await waitFor(() => expect(writeText).toHaveBeenCalledWith(link.value));
    expect(await screen.findByText('Link copied.')).toBeTruthy();
  });

  it('submits a pasted list and reports rejected rows with their reason', async () => {
    const batch = vi.spyOn(invitationApi, 'createBatch').mockResolvedValue({
      created: 1,
      rejected: 2,
      items: [
        { email: 'ok@example.org', created: true, issued: issued({ ...pending, email: 'ok@example.org' }) },
        { email: 'dup@example.org', created: false, reason: 'invitation.alreadyRegistered' },
        { email: 'bad', created: false, reason: 'invitation.emailInvalid' },
      ],
    });
    setup();
    await screen.findByRole('table');
    fireEvent.click(screen.getByRole('button', { name: 'Create invitations' }));
    expect(await screen.findByText('Enter at least one email address.')).toBeTruthy();
    expect(batch).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText('Email addresses'), { target: { value: 'ok@example.org\ndup@example.org\nbad\n' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create invitations' }));
    await waitFor(() => expect(batch).toHaveBeenCalledWith(['ok@example.org', 'dup@example.org', 'bad'], 'STUDENT', 'en'));
    expect(await screen.findByText('Created: 1. Rejected: 2.')).toBeTruthy();
    expect(screen.getByText(/dup@example.org: Already registered/)).toBeTruthy();
    expect(screen.getByText(/bad: Invalid email/)).toBeTruthy();
    expect((screen.getByLabelText('Email addresses') as HTMLTextAreaElement).value).toBe('dup@example.org\nbad');
  });

  it('revokes and resends, showing a fresh link for the resend', async () => {
    const revoke = vi.spyOn(invitationApi, 'revoke').mockResolvedValue({ ...pending, status: 'REVOKED' });
    const resend = vi.spyOn(invitationApi, 'resend').mockResolvedValue(issued(pending));
    setup();
    const table = await screen.findByRole('table');
    fireEvent.click(within(table).getByRole('button', { name: 'Resend' }));
    await waitFor(() => expect(resend).toHaveBeenCalledWith(1));
    expect((await screen.findAllByDisplayValue(/register\?invite=/)).length).toBeGreaterThan(0);
    fireEvent.click(within(await screen.findByRole('table')).getByRole('button', { name: 'Revoke' }));
    await waitFor(() => expect(revoke).toHaveBeenCalledWith(1));
  });

  it('explains a duplicate invitation without leaking technical codes', async () => {
    vi.spyOn(invitationApi, 'create').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'invitation.duplicate' } },
    });
    setup();
    await screen.findByRole('table');
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'new@example.org' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create invitation' }));
    expect((await screen.findByRole('alert')).textContent).toBe('An active invitation for this email already exists. Resend or revoke it.');
  });

  it('filters by status and renders the Russian and Kazakh interface', async () => {
    setup('ru');
    expect(await screen.findByRole('heading', { name: 'Приглашения' })).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Статус'), { target: { value: 'PENDING' } });
    await waitFor(() => expect(invitationApi.list).toHaveBeenLastCalledWith(0, 'PENDING'));
  });

  it('renders the Kazakh interface', async () => {
    setup('kk');
    expect(await screen.findByRole('heading', { name: 'Шақырулар' })).toBeTruthy();
    await screen.findByRole('table');
    expect(within(screen.getByRole('table')).getByText('Күтуде')).toBeTruthy();
  });
});
