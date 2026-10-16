import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { dashboardApi } from './dashboard-api';

afterEach(() => vi.restoreAllMocks());

describe('dashboard API', () => {
  it('loads the role-discriminated dashboard from the current authenticated actor', async () => {
    const signal = new AbortController().signal;
    const payload = { role: 'STUDENT', projectCount: 4, myTaskCount: 8, dueSoonTasks: [], recentFeedback: [], leaderReviewCount: 1 };
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: payload });

    await expect(dashboardApi.get(signal)).resolves.toEqual(payload);
    expect(get).toHaveBeenCalledWith('api/dashboard', { signal });
  });
});
