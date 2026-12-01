import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AdminMentorAnalyticsDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { AdminAnalytics } from './admin-analytics';
import { adminAnalyticsApi } from './admin-analytics-api';

const base: AdminMentorAnalyticsDTO = {
  generatedAt: '2026-12-01T10:00:00Z',
  calibrationMinSample: 3,
  mentors: [],
  categories: [],
};

const withComparison: AdminMentorAnalyticsDTO = {
  ...base,
  period: { from: '2026-09-01', to: '2027-08-31' },
  comparison: {
    previousPeriod: { from: '2025-09-01', to: '2026-08-31' },
    metrics: [
      { key: 'completedProjects', current: 12, previous: 10, delta: 2 },
      { key: 'initialReviewMedianHours', current: 8, previous: 6.5, delta: 1.5 },
      { key: 'averageScore', current: 80 },
    ],
  },
};

const setup = (currentLocale: 'en' | 'ru' | 'kk' = 'en') =>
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
          locale: { currentLocale, loadedKeys: [currentLocale], lastChange: 0 },
        },
      })}
    >
      <AdminAnalytics />
    </Provider>,
  );

beforeEach(() => {
  vi.spyOn(adminAnalyticsApi, 'mentors').mockResolvedValue(base);
  vi.spyOn(adminAnalyticsApi, 'exportCsv').mockResolvedValue();
  vi.spyOn(adminAnalyticsApi, 'exportPdf').mockResolvedValue();
});
afterEach(() => vi.restoreAllMocks());

describe('department analytics period and exports', () => {
  it('starts with all time and shows no comparison', async () => {
    setup();
    await screen.findByRole('table', { name: 'Mentors' }).catch(() => undefined);
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledWith(undefined, { preset: 'ALL' }));
    expect(screen.queryByText('Compared with the previous period')).toBeNull();
  });

  it('reloads for a preset and renders accessible, colour-coded deltas against the previous period', async () => {
    vi.mocked(adminAnalyticsApi.mentors).mockResolvedValueOnce(base).mockResolvedValue(withComparison);
    setup();
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(1));
    fireEvent.change(screen.getByRole('combobox', { name: 'Period' }), { target: { value: 'YEAR' } });
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(2));
    const selection = vi.mocked(adminAnalyticsApi.mentors).mock.calls[1][1];
    expect(selection?.preset).toBe('YEAR');
    expect(selection?.from).toMatch(/^\d{4}-09-01$/);
    expect(selection?.to).toMatch(/^\d{4}-08-31$/);

    const region = await screen.findByRole('region', { name: 'Compared with the previous period' });
    expect(within(region).getByText('Previous period: 2025-09-01 - 2026-08-31')).toBeTruthy();
    const completed = region.querySelector('[data-metric="completedProjects"] .cf-period-delta') as HTMLElement;
    expect(completed.className).toContain('cf-period-delta-good');
    expect(completed.getAttribute('data-direction')).toBe('up');
    expect(within(completed).getByText('Projects completed: improved by 2')).toBeTruthy();
    const reaction = region.querySelector('[data-metric="initialReviewMedianHours"] .cf-period-delta') as HTMLElement;
    expect(reaction.className).toContain('cf-period-delta-bad');
    expect(within(reaction).getByText('Initial review, median h: worsened by 1.5')).toBeTruthy();
    expect(within(region).getByText('Average score: no comparison data')).toBeTruthy();
  });

  it('validates a custom range before it is applied', async () => {
    setup();
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(1));
    fireEvent.change(screen.getByRole('combobox', { name: 'Period' }), { target: { value: 'CUSTOM' } });
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2026-10-05' } });
    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2026-10-01' } });
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }));
    expect((await screen.findByRole('alert')).textContent).toBe('The start date must not be after the end date.');
    expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(1);

    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2026-10-31' } });
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }));
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(2));
    expect(vi.mocked(adminAnalyticsApi.mentors).mock.calls[1][1]).toEqual({ preset: 'CUSTOM', from: '2026-10-05', to: '2026-10-31' });
  });

  it('downloads CSV and PDF for the selected period in the interface language', async () => {
    setup('kk');
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(1));
    fireEvent.change(screen.getByRole('combobox', { name: 'Кезең' }), { target: { value: 'AUTUMN' } });
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(2));
    fireEvent.click(screen.getByRole('button', { name: 'CSV' }));
    await waitFor(() => expect(adminAnalyticsApi.exportCsv).toHaveBeenCalledTimes(1));
    expect(adminAnalyticsApi.exportCsv).toHaveBeenCalledWith(expect.objectContaining({ preset: 'AUTUMN' }), 'kk');
    fireEvent.click(screen.getByRole('button', { name: 'PDF' }));
    await waitFor(() => expect(adminAnalyticsApi.exportPdf).toHaveBeenCalledWith(expect.objectContaining({ preset: 'AUTUMN' }), 'kk'));
  });

  it('reports a failed export without losing the page', async () => {
    vi.mocked(adminAnalyticsApi.exportPdf).mockRejectedValue(new Error('boom'));
    setup();
    await waitFor(() => expect(adminAnalyticsApi.mentors).toHaveBeenCalledTimes(1));
    fireEvent.click(screen.getByRole('button', { name: 'PDF' }));
    expect((await screen.findByRole('alert')).textContent).toBe('The export could not be downloaded.');
  });
});
