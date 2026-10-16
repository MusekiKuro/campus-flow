import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { render, screen } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes } from 'react-router';
import { Storage } from 'react-jhipster';
import axios from 'axios';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import { draftState } from '../shared/draft-state';
import { Login } from './login';
import { Logout } from './logout';

const renderLogout = () => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: initialState,
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter initialEntries={['/logout']}>
        <Routes>
          <Route path="/logout" element={<Logout />} />
          <Route path="/login" element={<Login />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
};

afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
});

describe('CampusFlow logout component fixtures', () => {
  it('reports a confirmed server logout after the request succeeds', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'session-token');
    draftState.activate(7);
    draftState.set(7, 'profile', 'self', { firstName: 'Private draft' });
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ status: 204 });
    renderLogout();
    expect((await screen.findByText('You are signed out.')).textContent).toBe('You are signed out.');
    expect(post).toHaveBeenCalledWith('api/auth/logout');
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
    expect(draftState.get(7, 'profile', 'self')).toBeUndefined();
  });

  it('reports an unknown server outcome without claiming revocation', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'session-token');
    vi.spyOn(axios, 'post').mockRejectedValue(new Error('offline'));
    renderLogout();
    expect((await screen.findByText('Could not confirm sign out with the server. This browser session was cleared.')).textContent).toBe(
      'Could not confirm sign out with the server. This browser session was cleared.',
    );
    expect(Storage.session.get(AUTHENTICATION_TOKEN_KEY)).toBeUndefined();
  });
});
