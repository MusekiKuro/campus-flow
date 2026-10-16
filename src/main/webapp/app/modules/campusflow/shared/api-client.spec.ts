import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { campusApi, validPassword } from './api-client';

afterEach(() => vi.restoreAllMocks());

describe('CampusFlow password validation', () => {
  it('counts Unicode characters without trimming the password', () => {
    expect(validPassword('😀😀')).toBe(false);
    expect(validPassword('Ә'.repeat(36))).toBe(true);
    expect(validPassword('Ә'.repeat(37))).toBe(false);
    expect(validPassword(' ab ')).toBe(true);
    expect(validPassword('abc')).toBe(false);
  });

  it('enforces the BCrypt UTF-8 byte ceiling', () => {
    expect(validPassword('a'.repeat(72))).toBe(true);
    expect(validPassword('a'.repeat(73))).toBe(false);
  });
});

describe('CampusFlow notification API client', () => {
  it('requests the unread-only notification page with cancellation support', async () => {
    const signal = new AbortController().signal;
    const get = vi
      .spyOn(axios, 'get')
      .mockResolvedValue({ data: { content: [], page: 2, size: 20, totalElements: 0, totalPages: 0 } } as never);

    await campusApi.notifications(2, { unreadOnly: true, signal });

    expect(get).toHaveBeenCalledWith('api/notifications', {
      params: { page: 2, size: 20, unreadOnly: true },
      signal,
    });
  });

  it('passes cancellation through to the versioned mark-read request', async () => {
    const signal = new AbortController().signal;
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: {} } as never);

    await campusApi.markRead(19, 4, signal);

    expect(post).toHaveBeenCalledWith('api/notifications/19/read', { expectedVersion: 4 }, { signal });
  });
});
