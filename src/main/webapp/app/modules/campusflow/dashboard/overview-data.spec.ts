import type {
  MentorDashboardDTO,
  PageProjectSummaryDTO,
  PageTaskDTO,
  ProjectDTO,
  ProjectSummaryDTO,
  TaskDTO,
} from 'app/shared/api/campusflow';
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

const mentorDashboard: MentorDashboardDTO = {
  role: 'MENTOR',
  assignedCount: 21,
  activeCount: 18,
  submittedCount: 1,
  reviewCount: 1,
  completedCount: 1,
  problemCount: 1,
  overdueCount: 2,
};

const detail = (id: number, problemFlag: boolean): ProjectDTO => ({
  id,
  teamId: 5,
  categoryId: 2,
  mentorId: 4,
  title: `Project ${id}`,
  description: 'Project details',
  status: 'COMPLETED',
  startDate: '2026-09-01',
  deadline: '2026-10-10',
  createdByUserId: 3,
  problemFlag,
  submissionNumber: 1,
  version: 1,
  createdAt: '2026-09-01T00:00:00Z',
  updatedAt: '2026-10-10T00:00:00Z',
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

  it('scans every mentor project page with bounded detail reads so a late completed problem project is not hidden', async () => {
    const firstPageProjects = Array.from({ length: 20 }, (_, index) => {
      const id = index + 1;
      const status = id === 1 ? 'SUBMITTED' : id === 2 ? 'REVIEW' : id === 3 ? 'COMPLETED' : 'IN_PROGRESS';
      return summary(id, { status, deadline: `2026-10-${String(id).padStart(2, '0')}` });
    });
    const lateProblem = summary(21, { status: 'COMPLETED', deadline: '2026-10-01' });
    vi.spyOn(mentorApi, 'listProjects')
      .mockResolvedValueOnce(projectPage(firstPageProjects, 0, 21, 2))
      .mockResolvedValueOnce(projectPage([lateProblem], 1, 21, 2));
    let activeDetails = 0;
    let maximumActiveDetails = 0;
    const details = vi.spyOn(projectApi, 'detail').mockImplementation(async id => {
      activeDetails += 1;
      maximumActiveDetails = Math.max(maximumActiveDetails, activeDetails);
      await Promise.resolve();
      activeDetails -= 1;
      return detail(id, id === 21);
    });

    const result = await loadMentorOverview(mentorDashboard, new AbortController().signal);

    expect(mentorApi.listProjects).toHaveBeenNthCalledWith(1, 0, {}, expect.any(AbortSignal));
    expect(mentorApi.listProjects).toHaveBeenNthCalledWith(2, 1, {}, expect.any(AbortSignal));
    expect(result.submittedProjects.map(project => project.id)).toEqual([1]);
    expect(result.reviewProjects.map(project => project.id)).toEqual([2]);
    expect(result.projectsToWatch.some(project => project.summary.id === 21 && project.problemFlag)).toBe(true);
    expect(result.projectsToWatch.some(project => project.summary.status === 'COMPLETED' && !project.problemFlag)).toBe(false);
    expect(details).toHaveBeenCalledWith(21, expect.any(AbortSignal));
    expect(maximumActiveDetails).toBeLessThanOrEqual(4);
    expect(maximumActiveDetails).toBeGreaterThan(1);
  });

  it('fails the overview instead of reporting an empty problem list when scoped detail reads fail', async () => {
    vi.spyOn(mentorApi, 'listProjects').mockResolvedValue(projectPage([summary(1)], 0, 1, 1));
    vi.spyOn(projectApi, 'detail').mockRejectedValue(new Error('detail unavailable'));

    await expect(loadMentorOverview(mentorDashboard, new AbortController().signal)).rejects.toThrow('detail unavailable');
  });
});
