import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { MentorAnalyticsOverviewDTO, MentorPipelineAnalyticsDTO, MentorRubricAnalyticsDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { MentorAnalyticsPage } from './mentor-analytics';
import { mentorApi } from './mentor-api';

const comparison = (key: string, current: number, previous: number) => ({
  previousPeriod: { from: '2025-09-01', to: '2026-08-31' },
  metrics: [{ key, current, previous, delta: current - previous }],
});

const overview: MentorAnalyticsOverviewDTO = {
  totalProjects: 3,
  activeProjects: 2,
  atRiskProjects: 1,
  overdueProjects: 1,
  inactiveTeams: 0,
  reviewBottlenecks: 0,
  problemProjects: 0,
  projects: [],
  period: { from: '2026-09-01', to: '2027-08-31' },
  comparison: comparison('overdueProjects', 1, 3),
};
const velocity: MentorPipelineAnalyticsDTO = {
  stageFunnel: { DRAFT: 0, SUBMITTED: 0, APPROVED: 0, REJECTED: 0, IN_PROGRESS: 1, REVIEW: 0, COMPLETED: 2 },
  initialRejectionRate: 0,
  reviewReturnRate: 0,
  weeklyVelocity: [],
  comparison: comparison('tasksDone', 9, 4),
};
const rubric: MentorRubricAnalyticsDTO = {
  evaluatedCount: 0,
  averageTotalScore: 0,
  medianTotalScore: 0,
  criteria: [],
  scoreBuckets: [],
  categoryBreakdown: [],
};

const setup = () =>
  render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: {
            ...initialState,
            isAuthenticated: true,
            sessionHasBeenFetched: true,
            account: {
              id: 4,
              firstName: 'D',
              lastName: 'M',
              email: 'd@m.test',
              role: 'MENTOR',
              preferredLocale: 'en',
              enabled: true,
              version: 1,
            },
          },
          locale: { currentLocale: 'en', loadedKeys: [], lastChange: 0 },
        },
      })}
    >
      <MemoryRouter>
        <MentorAnalyticsPage />
      </MemoryRouter>
    </Provider>,
  );

beforeEach(() => {
  vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue(overview);
  vi.spyOn(mentorApi, 'analyticsVelocity').mockResolvedValue(velocity);
  vi.spyOn(mentorApi, 'analyticsEvaluations').mockResolvedValue(rubric);
  vi.spyOn(mentorApi, 'categories').mockResolvedValue([]);
  vi.spyOn(mentorApi, 'exportAnalyticsCsv').mockResolvedValue();
});
afterEach(() => vi.restoreAllMocks());

describe('mentor analytics period', () => {
  it('requests every block for the chosen semester and shows merged comparisons', async () => {
    setup();
    await screen.findByRole('heading', { name: 'Mentor analytics' });
    fireEvent.change(screen.getByRole('combobox', { name: 'Period' }), { target: { value: 'SPRING' } });
    await waitFor(() => expect(mentorApi.analyticsVelocity).toHaveBeenCalledTimes(2));
    const selection = expect.objectContaining({
      preset: 'SPRING',
      from: expect.stringMatching(/-02-01$/),
      to: expect.stringMatching(/-06-30$/),
    });
    expect(mentorApi.analyticsOverview).toHaveBeenLastCalledWith(expect.any(AbortSignal), selection);
    expect(mentorApi.analyticsVelocity).toHaveBeenLastCalledWith(8, expect.any(AbortSignal), selection);
    await waitFor(() => expect(mentorApi.analyticsEvaluations).toHaveBeenLastCalledWith(undefined, expect.any(AbortSignal), selection));

    const region = await screen.findByRole('region', { name: 'Compared with the previous period' });
    expect(within(region).getByText('Overdue projects: improved by 2')).toBeTruthy();
    expect(within(region).getByText('Tasks done: improved by 5')).toBeTruthy();
    expect((screen.getByLabelText('Window') as HTMLSelectElement).disabled).toBe(true);
  });

  it('exports the analytics CSV for the selected period and language', async () => {
    setup();
    await screen.findByRole('heading', { name: 'Mentor analytics' });
    fireEvent.change(screen.getByRole('combobox', { name: 'Period' }), { target: { value: 'AUTUMN' } });
    await waitFor(() => expect(mentorApi.analyticsOverview).toHaveBeenCalledTimes(2));
    fireEvent.click(screen.getByRole('button', { name: 'Analytics CSV' }));
    await waitFor(() => expect(mentorApi.exportAnalyticsCsv).toHaveBeenCalledWith(expect.objectContaining({ preset: 'AUTUMN' }), 'en'));
  });
});
