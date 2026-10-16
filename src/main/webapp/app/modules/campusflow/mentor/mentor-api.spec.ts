import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mentorApi } from './mentor-api';

describe('mentor API contract', () => {
  afterEach(() => vi.restoreAllMocks());

  it('requests the exact status-filtered server page', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 1, size: 20, totalElements: 24, totalPages: 2 } });
    await mentorApi.listProjects(1, { status: 'REVIEW', search: 'water' }, signal);
    expect(get).toHaveBeenCalledWith('api/projects', {
      params: { page: 1, size: 20, status: 'REVIEW', search: 'water' },
      signal,
    });
  });

  it('posts approval without a reason and rejection with its required reason', async () => {
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: {} });
    await mentorApi.approve(7, { expectedVersion: 4 });
    await mentorApi.reject(7, { expectedVersion: 4, reason: 'Add evidence' });
    expect(post).toHaveBeenNthCalledWith(1, 'api/projects/7/actions/approve', { expectedVersion: 4 });
    expect(post).toHaveBeenNthCalledWith(2, 'api/projects/7/actions/reject', { expectedVersion: 4, reason: 'Add evidence' });
  });
});
