import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AccountDTO, Locale, MentorAnalyticsOverviewDTO, MentorPipelineAnalyticsDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { mentorApi } from './mentor-api';
import { MentorAnalyticsPage } from './mentor-analytics';
import { MentorTeamsPage } from './mentor-teams';

const mentorAccount: AccountDTO = {
  id: 4,
  firstName: 'Dana',
  lastName: 'Mentor',
  email: 'dana@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};

const overviewSample: MentorAnalyticsOverviewDTO = {
  totalProjects: 3,
  activeProjects: 2,
  atRiskProjects: 2,
  overdueProjects: 1,
  inactiveTeams: 1,
  reviewBottlenecks: 1,
  problemProjects: 1,
  projects: [
    {
      projectId: 101,
      title: 'Solar Grid Monitor',
      teamId: 10,
      teamName: 'Helios',
      status: 'IN_PROGRESS',
      deadline: '2026-10-01',
      progressPercent: 35,
      lastActivityAt: '2026-10-05T10:00:00Z',
      daysSinceActivity: 15,
      riskReasons: ['OVERDUE_PROJECT', 'INACTIVE_TEAM', 'PROBLEM_FLAG'],
      overdueTaskCount: 3,
      uncheckedMilestoneCount: 0,
      problemFlag: true,
    },
    {
      projectId: 102,
      title: 'Library Bot',
      teamId: 10,
      teamName: 'Helios',
      status: 'REVIEW',
      deadline: '2026-11-15',
      progressPercent: 90,
      riskReasons: ['BOTTLENECK_REVIEW'],
      overdueTaskCount: 0,
      uncheckedMilestoneCount: 2,
      problemFlag: false,
    },
    {
      projectId: 103,
      title: 'Campus Map',
      teamId: 11,
      teamName: 'Atlas',
      status: 'COMPLETED',
      deadline: '2026-09-20',
      progressPercent: 100,
      lastActivityAt: '2026-09-19T12:00:00Z',
      daysSinceActivity: 30,
      riskReasons: [],
      overdueTaskCount: 0,
      uncheckedMilestoneCount: 0,
      problemFlag: false,
    },
  ],
};

const velocitySample: MentorPipelineAnalyticsDTO = {
  stageFunnel: {
    DRAFT: 0,
    SUBMITTED: 1,
    APPROVED: 0,
    REJECTED: 1,
    IN_PROGRESS: 2,
    REVIEW: 1,
    COMPLETED: 3,
  },
  initialRejectionRate: 0.25,
  reviewReturnRate: 0.125,
  medianReviewWaitHours: 14.5,
  weeklyVelocity: [
    { weekStart: '2026-10-05', tasksCreated: 4, tasksDone: 2, milestonesCompleted: 1 },
    { weekStart: '2026-10-12', tasksCreated: 6, tasksDone: 5, milestonesCompleted: 2 },
  ],
};

const renderWithRole = (ui: React.ReactElement, role: AccountDTO['role'] = 'MENTOR', currentLocale: Locale = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account: { ...mentorAccount, role },
      },
      locale: { currentLocale, loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter>{ui}</MemoryRouter>
    </Provider>,
  );
};

afterEach(() => vi.restoreAllMocks());

describe('MentorAnalyticsPage and MentorTeamsPage', () => {
  it('renders KPIs, risk radar filters, SVG charts, and toggles accessible data tables', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue(overviewSample);
    const velocitySpy = vi.spyOn(mentorApi, 'analyticsVelocity').mockResolvedValue(velocitySample);

    renderWithRole(<MentorAnalyticsPage />);

    expect(await screen.findByRole('heading', { name: 'Mentor analytics' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Solar Grid Monitor' }).getAttribute('href')).toBe('/projects/101/overview');
    expect(screen.getByRole('link', { name: 'Campus Map' })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Overdue' }));
    expect(screen.getByRole('link', { name: 'Solar Grid Monitor' })).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'Library Bot' })).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Deadline at risk' }));
    expect(screen.getByText('No projects match the selected risk filter.')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Any risk' }));
    expect(screen.getByRole('link', { name: 'Library Bot' })).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'Campus Map' })).toBeNull();

    const toggleButtons = screen.getAllByRole('button', { name: 'Show data table' });
    expect(toggleButtons).toHaveLength(2);
    fireEvent.click(toggleButtons[0]);
    expect(screen.getByRole('button', { name: 'Hide data table' })).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Window'), { target: { value: '12' } });
    await waitFor(() => expect(velocitySpy).toHaveBeenCalledWith(12, expect.any(AbortSignal)));
  });

  it('handles zero velocity and supports kk and ru locales', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue({ ...overviewSample, projects: [] });
    vi.spyOn(mentorApi, 'analyticsVelocity').mockResolvedValue({
      ...velocitySample,
      medianReviewWaitHours: undefined,
      weeklyVelocity: [{ weekStart: '2026-10-05', tasksCreated: 0, tasksDone: 0, milestonesCompleted: 0 }],
    });

    renderWithRole(<MentorAnalyticsPage />, 'MENTOR', 'ru');
    expect(await screen.findByRole('heading', { name: 'Аналитика наставника' })).toBeTruthy();
    expect(screen.getByText('За выбранный период нет данных об активности.')).toBeTruthy();
  });

  it('denies non-mentor users and retries on API error', async () => {
    renderWithRole(<MentorAnalyticsPage />, 'STUDENT');
    expect(await screen.findByText('You do not have access to this page.')).toBeTruthy();

    const overviewSpy = vi
      .spyOn(mentorApi, 'analyticsOverview')
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce(overviewSample);
    vi.spyOn(mentorApi, 'analyticsVelocity').mockResolvedValue(velocitySample);

    renderWithRole(<MentorAnalyticsPage />, 'MENTOR', 'kk');
    expect(await screen.findByRole('heading', { name: 'Жетекші аналитикасы' })).toBeTruthy();
    const retry = await screen.findByRole('button', { name: 'Қайталау' });
    fireEvent.click(retry);
    await waitFor(() => expect(overviewSpy).toHaveBeenCalledTimes(2));
  });

  it('renders MentorTeamsPage grouped by team and handles empty state', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview')
      .mockResolvedValueOnce(overviewSample)
      .mockResolvedValueOnce({ ...overviewSample, projects: [] });

    renderWithRole(<MentorTeamsPage />);
    expect(await screen.findByRole('heading', { name: 'Supervised teams' })).toBeTruthy();
    expect(screen.getByText('Helios')).toBeTruthy();
    expect(screen.getByText('Atlas')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Solar Grid Monitor' })).toBeTruthy();

    renderWithRole(<MentorTeamsPage />, 'MENTOR', 'kk');
    expect(await screen.findByText('Жетекшілік ететін командалар әлі жоқ.')).toBeTruthy();
  });

  it('renders FEAT-04 rubric evaluation analytics, highlights lowest criterion, filters by category, and exports CSV', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue(overviewSample);
    vi.spyOn(mentorApi, 'analyticsVelocity').mockResolvedValue(velocitySample);
    vi.spyOn(mentorApi, 'categories').mockResolvedValue([{ id: 5, nameKk: 'IT', nameRu: 'ИТ', nameEn: 'Information Tech', active: true }]);
    const evalSpy = vi
      .spyOn(mentorApi, 'analyticsEvaluations')
      .mockResolvedValueOnce({
        evaluatedCount: 4,
        averageTotalScore: 84.5,
        medianTotalScore: 86,
        lowestCriterion: 'TECHNICAL',
        criteria: [
          { criterion: 'IDEA', maxPoints: 15, avgScore: 13.5, avgPercent: 90, minScore: 12, maxScore: 15 },
          { criterion: 'IMPLEMENTATION', maxPoints: 30, avgScore: 26.1, avgPercent: 87, minScore: 22, maxScore: 29 },
          { criterion: 'TASK', maxPoints: 20, avgScore: 17.6, avgPercent: 88, minScore: 15, maxScore: 20 },
          { criterion: 'TECHNICAL', maxPoints: 20, avgScore: 14.0, avgPercent: 70, minScore: 11, maxScore: 18 },
          { criterion: 'PRESENTATION', maxPoints: 15, avgScore: 13.3, avgPercent: 88.7, minScore: 11, maxScore: 15 },
        ],
        scoreBuckets: [
          { label: '0-49', minScore: 0, maxScore: 49, count: 0 },
          { label: '50-69', minScore: 50, maxScore: 69, count: 1 },
          { label: '70-84', minScore: 70, maxScore: 84, count: 1 },
          { label: '85-100', minScore: 85, maxScore: 100, count: 2 },
        ],
        categoryBreakdown: [
          { categoryId: 5, nameKk: 'IT', nameRu: 'ИТ', nameEn: 'Information Tech', evaluatedCount: 4, averageTotalScore: 84.5 },
        ],
      })
      .mockResolvedValueOnce({
        evaluatedCount: 0,
        averageTotalScore: 0,
        medianTotalScore: 0,
        criteria: [],
        scoreBuckets: [],
        categoryBreakdown: [],
      });
    const exportSpy = vi.spyOn(mentorApi, 'exportGradesCsv').mockResolvedValue();

    renderWithRole(<MentorAnalyticsPage />, 'MENTOR', 'en');

    expect(await screen.findByRole('heading', { name: 'Evaluation analytics' })).toBeTruthy();
    expect(screen.getByText('Lowest %')).toBeTruthy();
    expect(screen.getByText('70%')).toBeTruthy();
    expect(screen.getByRole('progressbar', { name: 'Technical quality' }).getAttribute('aria-valuenow')).toBe('70');

    fireEvent.click(screen.getByRole('button', { name: 'Export grades (CSV)' }));
    await waitFor(() => expect(exportSpy).toHaveBeenCalledWith('en'));

    fireEvent.change(screen.getByLabelText('Category'), { target: { value: '5' } });
    await waitFor(() => expect(evalSpy).toHaveBeenLastCalledWith(5, expect.any(AbortSignal)));
    expect(await screen.findByText('No evaluated projects yet for this selection.')).toBeTruthy();

    // Accessible chart data tables live inside block .cf-sr-only wrappers (never bare table.cf-sr-only) to avoid 320px overflow.
    expect(document.querySelectorAll('table.cf-sr-only')).toHaveLength(0);
    expect(document.querySelectorAll('div.cf-sr-only > table.cf-analytics-table')).toHaveLength(2);
  });
});
