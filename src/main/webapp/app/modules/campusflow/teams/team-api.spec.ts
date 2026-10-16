import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { teamApi } from './team-api';

afterEach(() => vi.restoreAllMocks());

describe('team membership lifecycle API', () => {
  it('removes a team member with the current team version', async () => {
    const remove = vi.spyOn(axios, 'delete').mockResolvedValue({ status: 204 } as never);

    await teamApi.removeMember(3, 12, 4);

    expect(remove).toHaveBeenCalledWith('api/teams/3/members/12', { params: { expectedVersion: 4 } });
  });

  it('transfers leadership with the selected active member and current team version', async () => {
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: { id: 3, leaderId: 12, version: 5 } });

    await teamApi.transferLeadership(3, 12, 4);

    expect(post).toHaveBeenCalledWith('api/teams/3/transfer-leadership', { successorId: 12, expectedVersion: 4 });
  });
});
