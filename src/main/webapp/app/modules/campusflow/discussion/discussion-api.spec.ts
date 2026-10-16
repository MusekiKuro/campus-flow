import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { discussionApi } from './discussion-api';

describe('discussion API contract', () => {
  afterEach(() => vi.restoreAllMocks());

  it('keeps project and task comment contexts separate and passes cancellation', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: [] });

    await discussionApi.comments(7, undefined, signal);
    await discussionApi.comments(7, 21, signal);

    expect(get).toHaveBeenNthCalledWith(1, 'api/comments', { params: { projectId: 7 }, signal });
    expect(get).toHaveBeenNthCalledWith(2, 'api/comments', { params: { projectId: 7, taskId: 21 }, signal });
  });

  it('uses project version for creation and comment version for edits/deletes', async () => {
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: {} });
    const put = vi.spyOn(axios, 'put').mockResolvedValue({ data: {} });
    const remove = vi.spyOn(axios, 'delete').mockResolvedValue({ data: undefined });

    await discussionApi.createComment({ projectId: 7, taskId: 21, text: 'Hello', expectedVersion: 8 });
    await discussionApi.updateComment(31, { text: 'Edited', expectedVersion: 3 });
    await discussionApi.deleteComment(31, 4);

    expect(post).toHaveBeenCalledWith('api/comments', { projectId: 7, taskId: 21, text: 'Hello', expectedVersion: 8 });
    expect(put).toHaveBeenCalledWith('api/comments/31', { text: 'Edited', expectedVersion: 3 });
    expect(remove).toHaveBeenCalledWith('api/comments/31', { params: { expectedVersion: 4 } });
  });

  it('keeps feedback immutable and problem-flag clearing uses the actual endpoint payload', async () => {
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: [] });
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: {} });
    const put = vi.spyOn(axios, 'put').mockResolvedValue({ data: {} });
    const signal = new AbortController().signal;

    await discussionApi.feedback(7, signal);
    await discussionApi.createFeedback(7, { text: 'Useful feedback' });
    await discussionApi.problemFlag(7, { flagged: false, expectedVersion: 9 });

    expect(get).toHaveBeenCalledWith('api/projects/7/feedback', { signal });
    expect(post).toHaveBeenCalledWith('api/projects/7/feedback', { text: 'Useful feedback' });
    expect(put).toHaveBeenCalledWith('api/projects/7/problem-flag', { flagged: false, expectedVersion: 9 });
  });

  it('reads fresh project state for explicit conflict and unknown-write reconciliation', async () => {
    const signal = new AbortController().signal;
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: { id: 7, version: 10 } });

    await discussionApi.project(7, signal);

    expect(get).toHaveBeenCalledWith('api/projects/7', { signal });
  });
});
