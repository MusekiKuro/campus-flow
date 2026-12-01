import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AdminMentorAnalyticsDTO, AdminMentorLoadDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { AdminAnalytics } from './admin-analytics';
import { adminAnalyticsApi, sortMentors } from './admin-analytics-api';
import { analyticsText } from './admin-analytics-copy';

const mentor = (userId: number, lastName: string, overrides: Partial<AdminMentorLoadDTO> = {}): AdminMentorLoadDTO => ({
  userId,
  firstName: 'Name',
  lastName,
  assignedCount: 0,
  activeCount: 0,
  pendingReviewCount: 0,
  completedCount: 0,
  overdueCount: 0,
  problemCount: 0,
  initialReview: { sampleCount: 0 },
  finalReview: { sampleCount: 0 },
  calibration: { evaluatedCount: 0, sufficientSample: false },
  ...overrides,
});

const data: AdminMentorAnalyticsDTO = {
  generatedAt: '2026-12-01T10:00:00Z',
  calibrationMinSample: 3,
  departmentAverageScore: 72.5,
  mentors: [
    mentor(1, 'Zhaksy', {
      activeCount: 2,
      pendingReviewCount: 5,
      initialReview: { sampleCount: 2, medianHours: 4.5, averageHours: 5 },
      calibration: { evaluatedCount: 1, sufficientSample: false, averageTotalScore: 90 },
    }),
    mentor(2, 'Abenov', { activeCount: 7, pendingReviewCount: 1, initialReview: { sampleCount: 1, medianHours: 20, averageHours: 20 } }),
    mentor(3, 'Mukhametov', { activeCount: 4, pendingReviewCount: 3 }),
  ],
  categories: [
    { categoryId: 9, nameKk: 'Санат', nameRu: 'Категория', nameEn: 'Web', submittedCount: 6, inProgressCount: 3, completedCount: 1 },
  ],
};

const setup = () =>
  render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: {
            ...initialState,
            account: {
              id: 1,
              firstName: 'A',
              lastName: 'B',
              email: 'a@b.test',
              role: 'ADMIN',
              preferredLocale: 'en',
              enabled: true,
              version: 0,
            },
            isAuthenticated: true,
            sessionHasBeenFetched: true,
          },
          locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
        },
      })}
    >
      <AdminAnalytics />
    </Provider>,
  );

const names = () =>
  within(screen.getByRole('table', { name: 'Mentors' }))
    .getAllByRole('row')
    .slice(1)
    .map(row => within(row).getAllByRole('cell')[0].textContent);

beforeEach(() => {
  vi.spyOn(adminAnalyticsApi, 'mentors').mockResolvedValue(data);
});
afterEach(() => vi.restoreAllMocks());

describe('sortMentors', () => {
  it('sorts numerically and keeps missing values last in both directions', () => {
    expect(sortMentors(data.mentors, 'activeCount', 'desc').map(row => row.userId)).toEqual([2, 3, 1]);
    expect(sortMentors(data.mentors, 'activeCount', 'asc').map(row => row.userId)).toEqual([1, 3, 2]);
    expect(sortMentors(data.mentors, 'initialMedian', 'asc').map(row => row.userId)).toEqual([1, 2, 3]);
    expect(sortMentors(data.mentors, 'initialMedian', 'desc').map(row => row.userId)).toEqual([2, 1, 3]);
    expect(sortMentors(data.mentors, 'name', 'asc').map(row => row.lastName)).toEqual(['Abenov', 'Mukhametov', 'Zhaksy']);
  });
});

describe('admin analytics page', () => {
  it('shows mentors, category totals and flags tiny evaluation samples', async () => {
    setup();
    await screen.findByRole('table', { name: 'Mentors' });
    expect(names()).toEqual(['Name Abenov', 'Name Mukhametov', 'Name Zhaksy']);
    expect(screen.getByText('Web')).toBeTruthy();
    expect(screen.getByText('Department average score: 72.5')).toBeTruthy();
    expect(screen.getByTitle('Fewer than 3 evaluations: do not draw conclusions yet.')).toBeTruthy();
  });

  it('re-sorts when a column header is activated and flips direction on the second click', async () => {
    setup();
    await screen.findByRole('table', { name: 'Mentors' });
    fireEvent.click(screen.getByRole('button', { name: 'Sort by Active' }));
    expect(names()).toEqual(['Name Zhaksy', 'Name Mukhametov', 'Name Abenov']);
    expect(screen.getByRole('columnheader', { name: /Active/ }).getAttribute('aria-sort')).toBe('ascending');
    fireEvent.click(screen.getByRole('button', { name: 'Sort by Active' }));
    expect(names()).toEqual(['Name Abenov', 'Name Mukhametov', 'Name Zhaksy']);
    expect(screen.getByRole('columnheader', { name: /Active/ }).getAttribute('aria-sort')).toBe('descending');
  });

  it('offers a retry when the read fails', async () => {
    vi.spyOn(adminAnalyticsApi, 'mentors').mockRejectedValueOnce(new Error('boom')).mockResolvedValue(data);
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Try again' }));
    await waitFor(() => expect(screen.getByRole('table', { name: 'Mentors' })).toBeTruthy());
  });

  it('ships the workload hint in every language', () => {
    expect(analyticsText('en', 'loadHint', { active: 4, pending: 1 })).toBe('active: 4 · in review: 1');
    expect(analyticsText('ru', 'loadHint', { active: 4, pending: 1 })).toBe('активных: 4 · на проверке: 1');
    expect(analyticsText('kk', 'loadHint', { active: 4, pending: 1 })).toBe('белсенді: 4 · тексеруде: 1');
  });
});
