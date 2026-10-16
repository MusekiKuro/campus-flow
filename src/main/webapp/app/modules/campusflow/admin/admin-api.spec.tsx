import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { adminApi } from './admin-api';

afterEach(() => vi.restoreAllMocks());

describe('admin API contract', () => {
  it('passes role and enabled filters to the server on the requested page', async () => {
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 2, size: 20, totalElements: 41, totalPages: 3 } });
    await adminApi.users(2, { role: 'MENTOR', enabled: true });
    expect(get).toHaveBeenCalledWith('api/admin/users', { params: { page: 2, size: 20, role: 'MENTOR', enabled: true } });
  });

  it('uses versioned DELETE for users and categories', async () => {
    const del = vi.spyOn(axios, 'delete').mockResolvedValue({});
    await adminApi.deleteUser(8, 3);
    await adminApi.deleteCategory(11, 4);
    expect(del).toHaveBeenNthCalledWith(1, 'api/admin/users/8', { params: { expectedVersion: 3 } });
    expect(del).toHaveBeenNthCalledWith(2, 'api/categories/11', { params: { expectedVersion: 4 } });
  });

  it('searches open and closed teams through the canonical admin list', async () => {
    const closed = { id: 9, name: 'Archive', description: '', memberCount: 0, version: 5, createdAt: '', closedAt: '2026-10-14T00:00:00Z' };
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: [closed] });

    await expect(adminApi.teams('Archive')).resolves.toEqual([closed]);

    expect(get).toHaveBeenCalledWith('api/admin/teams', { params: { search: 'Archive' }, signal: undefined });
  });

  it('loads the active roster for an open team and closes with the selected version', async () => {
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: [] });
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: { id: 9, closedAt: '2026-10-14T00:00:00Z' } });
    const signal = new AbortController().signal;

    await adminApi.teamMembers(9, signal);
    await expect(adminApi.closeTeam(9, 5)).resolves.toEqual({ id: 9, closedAt: '2026-10-14T00:00:00Z' });

    expect(get).toHaveBeenCalledWith('api/teams/9/members', { signal });
    expect(post).toHaveBeenCalledWith('api/admin/teams/9/close', { expectedVersion: 5 });
  });
});
