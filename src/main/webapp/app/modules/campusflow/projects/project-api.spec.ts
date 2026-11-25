import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { projectApi } from './project-api';

afterEach(() => vi.restoreAllMocks());

describe('project API reads', () => {
  it('passes cancellation through for scoped project pages and detail reads', async () => {
    const controller = new AbortController();
    vi.spyOn(axios, 'get').mockResolvedValue({ data: { content: [], page: 2, size: 20, totalElements: 0, totalPages: 0 } });

    await projectApi.list(2, { search: 'robotics', status: 'IN_PROGRESS', teamId: 3 }, controller.signal);
    await projectApi.detail(7, controller.signal);

    expect(axios.get).toHaveBeenNthCalledWith(1, 'api/projects', {
      params: { page: 2, size: 20, search: 'robotics', status: 'IN_PROGRESS', teamId: 3 },
      signal: controller.signal,
    });
    expect(axios.get).toHaveBeenNthCalledWith(2, 'api/projects/7', { signal: controller.signal });
  });

  it('keeps create and update as versioned writes without cancellation', async () => {
    const project = { id: 7 };
    vi.spyOn(axios, 'post').mockResolvedValue({ data: project });
    vi.spyOn(axios, 'put').mockResolvedValue({ data: project });

    await projectApi.create({
      title: 'Project',
      description: 'Description',
      teamId: 3,
      categoryId: 4,
      startDate: '2026-10-13',
      deadline: '2026-10-20',
    });
    await projectApi.update(7, {
      title: 'Project',
      description: 'Description',
      categoryId: 4,
      startDate: '2026-10-13',
      deadline: '2026-10-20',
      expectedVersion: 2,
    });

    expect(axios.post).toHaveBeenCalledWith('api/projects', {
      title: 'Project',
      description: 'Description',
      teamId: 3,
      categoryId: 4,
      startDate: '2026-10-13',
      deadline: '2026-10-20',
    });
    expect(axios.put).toHaveBeenCalledWith('api/projects/7', {
      title: 'Project',
      description: 'Description',
      categoryId: 4,
      startDate: '2026-10-13',
      deadline: '2026-10-20',
      expectedVersion: 2,
    });
  });

  it('uses the canonical direct summary, readiness, final-submit and historical-member routes', async () => {
    const controller = new AbortController();
    vi.spyOn(axios, 'get').mockResolvedValue({ data: [] } as never);
    vi.spyOn(axios, 'post').mockResolvedValue({ data: { id: 7 } } as never);

    await projectApi.summary(7, controller.signal);
    await projectApi.members(7, controller.signal);
    await projectApi.readiness(7, controller.signal);
    await projectApi.submissionMembers(7, controller.signal);
    await projectApi.finalSubmit(7, 5);

    expect(axios.get).toHaveBeenNthCalledWith(1, 'api/projects/7/summary', { signal: controller.signal });
    expect(axios.get).toHaveBeenNthCalledWith(2, 'api/projects/7/members', { signal: controller.signal });
    expect(axios.get).toHaveBeenNthCalledWith(3, 'api/projects/7/readiness', { signal: controller.signal });
    expect(axios.get).toHaveBeenNthCalledWith(4, 'api/projects/7/submission-members', { signal: controller.signal });
    expect(axios.post).toHaveBeenCalledWith('api/projects/7/final-review/submit', { expectedVersion: 5 });
  });

  it('removes a project member with the current project version', async () => {
    const remove = vi.spyOn(axios, 'delete').mockResolvedValue({ status: 204 } as never);

    await projectApi.removeMember(7, 12, 5);

    expect(remove).toHaveBeenCalledWith('api/projects/7/members/12', { params: { expectedVersion: 5 } });
  });

  it('sends the confirmed version and optional admin reason when deleting a project', async () => {
    const remove = vi.spyOn(axios, 'delete').mockResolvedValue({ status: 204 } as never);

    await projectApi.remove(7, 4);
    await projectApi.remove(8, 5, 'Duplicate project');

    expect(remove).toHaveBeenNthCalledWith(1, 'api/projects/7', { params: { expectedVersion: 4 } });
    expect(remove).toHaveBeenNthCalledWith(2, 'api/projects/8', { params: { expectedVersion: 5, reason: 'Duplicate project' } });
  });

  it('uses the canonical evaluation, return-for-changes and atomic accept routes', async () => {
    const controller = new AbortController();
    const evaluation = { projectId: 7, totalScore: 89 };
    vi.spyOn(axios, 'get').mockResolvedValue({ data: evaluation } as never);
    vi.spyOn(axios, 'post').mockResolvedValue({ data: evaluation } as never);
    const request = {
      ideaScore: 13,
      implementationScore: 27,
      taskScore: 18,
      technicalScore: 17,
      presentationScore: 14,
      feedback: 'A complete review.',
      expectedVersion: 5,
    };

    await projectApi.evaluation(7, controller.signal);
    await projectApi.returnForChanges(7, { expectedVersion: 5, reason: 'Please revise the method.' }, controller.signal);
    await projectApi.acceptAndEvaluate(7, request, controller.signal);

    expect(axios.get).toHaveBeenCalledWith('api/projects/7/evaluation', { signal: controller.signal });
    expect(axios.post).toHaveBeenNthCalledWith(
      1,
      'api/projects/7/final-review/return',
      {
        expectedVersion: 5,
        reason: 'Please revise the method.',
      },
      { signal: controller.signal },
    );
    expect(axios.post).toHaveBeenNthCalledWith(2, 'api/projects/7/final-review/accept', request, { signal: controller.signal });
  });
});
