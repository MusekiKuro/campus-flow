import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { render, screen } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { Overview } from './overview';

const renderOverview = (role?: 'STUDENT' | 'MENTOR' | 'ADMIN') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: Boolean(role),
        sessionHasBeenFetched: true,
        account: role ? { id: 7, firstName: 'Aliya', role } : {},
      },
      locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter>
        <Overview />
      </MemoryRouter>
    </Provider>,
  );
};

afterEach(() => vi.restoreAllMocks());

describe('CampusFlow role overview links', () => {
  it('keeps the unauthenticated welcome and sign-in actions', () => {
    renderOverview();

    expect(screen.getByRole('heading', { name: 'Your workspace' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Sign in' }).getAttribute('href')).toBe('/login');
    expect(screen.getByRole('link', { name: 'Create account' }).getAttribute('href')).toBe('/account/register');
  });

  it('gives students links to their projects, teams, and notifications', () => {
    renderOverview('STUDENT');

    expect(screen.getByRole('link', { name: 'Projects' }).getAttribute('href')).toBe('/projects');
    expect(screen.getByRole('link', { name: 'Teams' }).getAttribute('href')).toBe('/teams');
    expect(screen.getByRole('link', { name: 'Notifications' }).getAttribute('href')).toBe('/notifications');
    expect(screen.queryByText('This section is not available yet.')).toBeNull();
  });

  it('gives mentors links to assigned projects, reviews, and notifications', () => {
    renderOverview('MENTOR');

    expect(screen.getByRole('link', { name: 'Assigned projects' }).getAttribute('href')).toBe('/mentor/projects');
    expect(screen.getByRole('link', { name: 'Project reviews' }).getAttribute('href')).toBe('/mentor/reviews');
    expect(screen.getByRole('link', { name: 'Notifications' }).getAttribute('href')).toBe('/notifications');
  });

  it('gives administrators links to users, projects, categories, and notifications', () => {
    renderOverview('ADMIN');

    expect(screen.getByRole('link', { name: 'Users' }).getAttribute('href')).toBe('/admin/users');
    expect(screen.getByRole('link', { name: 'All projects' }).getAttribute('href')).toBe('/admin/projects');
    expect(screen.getByRole('link', { name: 'Categories' }).getAttribute('href')).toBe('/admin/categories');
    expect(screen.getByRole('link', { name: 'Notifications' }).getAttribute('href')).toBe('/notifications');
  });
});
