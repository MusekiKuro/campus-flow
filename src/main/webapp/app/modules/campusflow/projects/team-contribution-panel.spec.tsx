import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AccountDTO, GlobalRole, Locale, ProjectContributionsDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { projectApi } from './project-api';
import { TeamContributionPanel } from './team-contribution-panel';

const baseAccount: AccountDTO = {
  id: 4,
  firstName: 'Dana',
  lastName: 'Mentor',
  email: 'dana@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};

const sampleContributions: ProjectContributionsDTO = {
  projectId: 12,
  totalDoneTasks: 10,
  participants: [
    {
      user: { id: 7, firstName: 'Aliya', lastName: 'Leader' },
      teamRole: 'LEADER',
      activeMember: true,
      todoCount: 1,
      inProgressCount: 2,
      reviewCount: 0,
      doneCount: 8,
      overdueTaskCount: 0,
      returnedFromReviewCount: 1,
      commentCount: 5,
      attachmentCount: 2,
      lastActivityAt: '2026-10-14T08:00:00Z',
      flags: ['WORKLOAD_SKEW'],
    },
    {
      user: { id: 8, firstName: 'Timur', lastName: 'Member' },
      teamRole: 'MEMBER',
      activeMember: false,
      todoCount: 1,
      inProgressCount: 0,
      reviewCount: 0,
      doneCount: 0,
      overdueTaskCount: 1,
      returnedFromReviewCount: 0,
      commentCount: 0,
      attachmentCount: 0,
      flags: ['ZERO_ACTIVITY'],
    },
  ],
};

const renderPanel = (role: GlobalRole, isLeader = false, currentLocale: Locale = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account: { ...baseAccount, role },
      },
      locale: { currentLocale, loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <TeamContributionPanel projectId={12} role={role} isLeader={isLeader} />
    </Provider>,
  );
};

afterEach(() => vi.restoreAllMocks());

describe('TeamContributionPanel', () => {
  it('renders participant metrics and attention flags for mentor and leader', async () => {
    const spy = vi.spyOn(projectApi, 'contributions').mockResolvedValue(sampleContributions);

    renderPanel('MENTOR');

    expect(await screen.findByRole('heading', { name: 'Team member contributions' })).toBeTruthy();
    expect(screen.getByText('Completed tasks: 10')).toBeTruthy();
    expect(screen.getByText('Aliya Leader')).toBeTruthy();
    expect(screen.getByText('Timur Member')).toBeTruthy();
    expect(screen.getByText('(Left)')).toBeTruthy();
    expect(screen.getByText('Workload skew')).toBeTruthy();
    expect(screen.getByText('Zero activity')).toBeTruthy();
    expect(spy).toHaveBeenCalledWith(12, expect.any(AbortSignal));

    renderPanel('STUDENT', true, 'ru');
    expect(await screen.findByRole('heading', { name: 'Вклад участников команды' })).toBeTruthy();
  });

  it('does not fetch or render for regular student members', () => {
    const spy = vi.spyOn(projectApi, 'contributions');
    const { container } = renderPanel('STUDENT', false);
    expect(container.firstChild).toBeNull();
    expect(spy).not.toHaveBeenCalled();
  });

  it('handles empty participants and retries on transient errors', async () => {
    const spy = vi
      .spyOn(projectApi, 'contributions')
      .mockRejectedValueOnce(new Error('network'))
      .mockResolvedValueOnce({ projectId: 12, totalDoneTasks: 0, participants: [] });

    renderPanel('ADMIN', false, 'kk');

    const retry = await screen.findByRole('button', { name: 'Қайталау' });
    fireEvent.click(retry);
    await waitFor(() => expect(spy).toHaveBeenCalledTimes(2));
    expect(await screen.findByText('Қатысушылар бойынша деректер әлі жоқ.')).toBeTruthy();
  });
});
