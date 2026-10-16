import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { projectAssignmentApi } from './project-assignment-api';

describe('project assignment API contract', () => {
  afterEach(() => vi.restoreAllMocks());

  it('loads mentor candidates from the real paginated admin user endpoint', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 2, size: 100, totalElements: 201, totalPages: 3 } });
    await projectAssignmentApi.listMentors(2, signal);
    expect(get).toHaveBeenCalledWith('api/admin/users', {
      params: { page: 2, size: 100, role: 'MENTOR', enabled: true },
      signal,
    });
  });

  it('filters projects on the server and assigns with the supplied project version', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } });
    const put = vi.spyOn(axios, 'put').mockResolvedValue({ data: {} });
    await projectAssignmentApi.listProjects(0, { mentorAssigned: false, search: 'water', status: 'APPROVED' }, signal);
    await projectAssignmentApi.assign(7, { mentorId: 22, expectedVersion: 4 });
    expect(get).toHaveBeenCalledWith('api/projects', {
      params: { page: 0, size: 20, mentorAssigned: false, search: 'water', status: 'APPROVED' },
      signal,
    });
    expect(put).toHaveBeenCalledWith('api/projects/7/mentor', { mentorId: 22, expectedVersion: 4 });
  });
});
