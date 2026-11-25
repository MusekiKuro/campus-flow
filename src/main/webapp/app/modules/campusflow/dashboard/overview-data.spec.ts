import type { MentorAnalyticsOverviewDTO, PageProjectSummaryDTO, PageTaskDTO, ProjectSummaryDTO, TaskDTO } from 'app/shared/api/campusflow';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mentorApi } from '../mentor/mentor-api';
import { projectApi } from '../projects/project-api';
import { taskApi } from '../tasks/task-api';
import { getAlmatyToday, loadMentorOverview, loadStudentOverview, shiftLocalDate } from './overview-data';

const summary = (id: number, overrides: Partial<ProjectSummaryDTO> = {}): ProjectSummaryDTO => ({
  id,
  teamId: 5,
  teamName: `Team ${id}`,
  categoryId: 2,
  title: `Project ${id}`,
  status: 'IN_PROGRESS',
  deadline: '2026-10-20',
  progressPercent: 25,
  version: 1,
  ...overrides,
});

const projectPage = (content: ProjectSummaryDTO[], page: number, totalElements: number, totalPages: number): PageProjectSummaryDTO => ({
  content,
  page,
  size: 20,
  totalElements,
  totalPages,
});

const taskPage = (totalElements: number): PageTaskDTO => ({
  content: [] as TaskDTO[],
  page: 0,
  size: 1,
  totalElements,
  totalPages: totalElements ? totalElements : 0,
});

afterEach(() => vi.restoreAllMocks());

describe('dashboard overview data', () => {
  it('uses Almaty calendar dates across the UTC day boundary', () => {
    expect(getAlmatyToday(new Date('2026-10-14T20:00:00Z'))).toBe('2026-10-15');
    expect(shiftLocalDate('2026-03-01', -1)).toBe('2026-02-28');
  });

  it('loads accessible student projects and derives completed and overdue counts from filtered server totals', async () => {
    const visibleProjects = Array.from({ length: 8 }, (_, index) => summary(index + 1));
    vi.spyOn(projectApi, 'list').mockResolvedValue(projectPage(visibleProjects, 0, 8, 1));
    const requests: { filters: Record<string, unknown>; size: number }[] = [];
    vi.spyOn(taskApi, 'myTasks').mockImplementation((_page, filters, size = 20) => {
      requests.push({ filters, size });
      return Promise.resolve(
        taskPage(filters.status === 'DONE' ? 15 : filters.status === 'TODO' ? 2 : filters.status === 'IN_PROGRESS' ? 3 : 4),
      );
    });

    const result = await loadStudentOverview(new AbortController().signal);

    expect(result.projects.map(project => project.id)).toEqual([1, 2, 3, 4, 5]);
    expect(result.completedTaskCount).toBe(15);
    expect(result.overdueTaskCount).toBe(9);
    expect(projectApi.list).toHaveBeenCalledWith(0, {}, expect.any(AbortSignal));
    expect(requests).toHaveLength(4);
    expect(requests.every(request => request.size === 1)).toBe(true);
    expect(requests.find(request => request.filters.status === 'DONE')?.filters).toEqual({ status: 'DONE' });
    const overdueDeadline = shiftLocalDate(getAlmatyToday(), -1);
    expect(requests.filter(request => request.filters.status !== 'DONE')).toEqual([
      { filters: { status: 'TODO', deadlineTo: overdueDeadline }, size: 1 },
      { filters: { status: 'IN_PROGRESS', deadlineTo: overdueDeadline }, size: 1 },
      { filters: { status: 'REVIEW', deadlineTo: overdueDeadline }, size: 1 },
    ]);
  });

  it('loads mentor overview from single server analytics DTO without N+1 calls', async () => {
    const analytics: MentorAnalyticsOverviewDTO = {
      totalProjects: 3,
      activeProjects: 2,
      atRiskProjects: 1,
      overdueProjects: 0,
      inactiveTeams: 0,
      reviewBottlenecks: 0,
      problemProjects: 1,
      projects: [
        {
          projectId: 1,
          title: 'Submitted 1',
          teamId: 5,
          teamName: 'Team 1',
          status: 'SUBMITTED',
          deadline: '2026-10-18',
          progressPercent: 10,
          riskReasons: [],
          overdueTaskCount: 0,
          uncheckedMilestoneCount: 0,
          problemFlag: false,
        },
        {
          projectId: 2,
          title: 'Review 2',
          teamId: 5,
          teamName: 'Team 2',
          status: 'REVIEW',
          deadline: '2026-10-19',
          progressPercent: 90,
          riskReasons: [],
          overdueTaskCount: 0,
          uncheckedMilestoneCount: 0,
          problemFlag: false,
        },
        {
          projectId: 21,
          title: 'Flagged 21',
          teamId: 6,
          teamName: 'Team 21',
          status: 'COMPLETED',
          deadline: '2026-10-01',
          progressPercent: 100,
          riskReasons: ['PROBLEM_FLAG'],
          overdueTaskCount: 0,
          uncheckedMilestoneCount: 0,
          problemFlag: true,
        },
      ],
    };
    const spy = vi.spyOn(mentorApi, 'analyticsOverview').mockResolvedValue(analytics);

    const result = await loadMentorOverview(new AbortController().signal);

    expect(spy).toHaveBeenCalledTimes(1);
    expect(result.submittedProjects.map(item => item.projectId)).toEqual([1]);
    expect(result.reviewProjects.map(item => item.projectId)).toEqual([2]);
    expect(result.projectsToWatch.map(item => item.projectId)).toEqual([21, 1, 2]);
  });

  it('fails the overview when analyticsOverview fails', async () => {
    vi.spyOn(mentorApi, 'analyticsOverview').mockRejectedValue(new Error('analytics unavailable'));

    await expect(loadMentorOverview(new AbortController().signal)).rejects.toThrow('analytics unavailable');
  });
});
