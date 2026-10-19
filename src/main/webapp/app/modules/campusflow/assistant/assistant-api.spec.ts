import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { assistantApi } from './assistant-api';

afterEach(() => vi.restoreAllMocks());

describe('assistant API', () => {
  it('allows two sequential provider deadlines for chat without lengthening status', async () => {
    const post = vi.spyOn(axios, 'post').mockResolvedValue({
      data: { answer: 'ok', sources: [], contextLimited: false, asOf: '2026-10-19T00:00:00Z', model: 'openrouter/free' },
    });
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { enabled: true, provider: 'openrouter', model: 'openrouter/free' } });
    const signal = new AbortController().signal;

    await assistantApi.status(7, signal);
    await assistantApi.chat(7, { question: 'Status?', locale: 'en', history: [] }, signal);

    expect(get).toHaveBeenCalledWith('api/projects/7/assistant/status', { signal });
    expect(post).toHaveBeenCalledWith(
      'api/projects/7/assistant/chat',
      { question: 'Status?', locale: 'en', history: [] },
      { signal, timeout: 65000 },
    );
  });
});
