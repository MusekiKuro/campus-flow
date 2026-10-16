import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { taskApi } from './task-api';

afterEach(() => vi.restoreAllMocks());

describe('current actor task queries', () => {
  it('passes all filters, page size, stable sort, and cancellation to My Tasks without an actor id', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 3, size: 50, totalElements: 0, totalPages: 0 } });

    await taskApi.myTasks(
      3,
      { teamId: 5, projectId: 12, status: 'IN_PROGRESS', priority: 'HIGH', deadlineFrom: '2026-10-14', deadlineTo: '2026-10-30' },
      50,
      'deadline,asc',
      signal,
    );

    expect(get).toHaveBeenCalledWith('api/my-tasks', {
      params: {
        page: 3,
        size: 50,
        sort: 'deadline,asc',
        teamId: 5,
        projectId: 12,
        status: 'IN_PROGRESS',
        priority: 'HIGH',
        deadlineFrom: '2026-10-14',
        deadlineTo: '2026-10-30',
      },
      signal,
    });
    expect(get).not.toHaveBeenCalledWith(
      'api/my-tasks',
      expect.objectContaining({ params: expect.objectContaining({ assigneeId: expect.anything() }) }),
    );
  });

  it('uses the dedicated leader-review endpoint and keeps it independent from personal assignments', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } });

    await taskApi.leaderReviews(0, 20, 'deadline,asc', signal);

    expect(get).toHaveBeenCalledWith('api/leader/task-reviews', {
      params: { page: 0, size: 20, sort: 'deadline,asc' },
      signal,
    });
  });
});
