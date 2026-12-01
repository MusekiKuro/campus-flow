import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mentorApi } from '../mentor/mentor-api';
import { message, supportedLocales } from '../shared/locale';
import { navigationFor } from './app-shell';

describe('head of department (HEAD-01)', () => {
  afterEach(() => vi.restoreAllMocks());

  it('has a read-only menu without any administration or editing pages', () => {
    const targets = navigationFor('HEAD').map(item => item.to);
    expect(targets).toEqual(expect.arrayContaining(['/projects', '/calendar', '/admin/analytics']));
    for (const forbidden of [
      '/admin/users',
      '/admin/invitations',
      '/admin/categories',
      '/admin/templates',
      '/admin/teams',
      '/admin/projects',
    ]) {
      expect(targets).not.toContain(forbidden);
    }
  });

  it('names the role in every language', () => {
    expect(message('en', 'head')).toBe('Head of department');
    expect(message('ru', 'head')).toBe('Заведующий кафедрой');
    expect(message('kk', 'head')).toBe('Кафедра меңгерушісі');
    for (const locale of supportedLocales) {
      expect(message(locale, 'adminHead')).toBe(message(locale, 'head'));
      expect(message(locale, 'dashboardHeadTitle')).toBeTruthy();
    }
  });

  it('asks the server for the chosen mentor and keeps the mentor calls unchanged otherwise', async () => {
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: {} });
    await mentorApi.analyticsOverview(undefined, undefined, 7);
    await mentorApi.analyticsVelocity(8, undefined, undefined, 7);
    await mentorApi.analyticsEvaluations(3, undefined, undefined, 7);
    expect(get).toHaveBeenNthCalledWith(1, 'api/mentor/analytics/overview', { params: { mentorId: 7 }, signal: undefined });
    expect(get).toHaveBeenNthCalledWith(2, 'api/mentor/analytics/velocity', { params: { weeks: 8, mentorId: 7 }, signal: undefined });
    expect(get).toHaveBeenNthCalledWith(3, 'api/mentor/analytics/evaluations', {
      params: { categoryId: 3, mentorId: 7 },
      signal: undefined,
    });
    get.mockClear();
    await mentorApi.analyticsVelocity(12);
    expect(get).toHaveBeenCalledWith('api/mentor/analytics/velocity', { params: { weeks: 12 }, signal: undefined });
  });
});
