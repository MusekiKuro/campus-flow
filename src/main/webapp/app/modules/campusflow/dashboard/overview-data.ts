import type { MentorAnalyticsOverviewDTO, MentorProjectHealthDTO, ProjectSummaryDTO } from 'app/shared/api/campusflow';
import { mentorApi } from '../mentor/mentor-api';
import { projectApi } from '../projects/project-api';
import { taskApi } from '../tasks/task-api';

export type StudentOverviewData = {
  projects: ProjectSummaryDTO[];
  completedTaskCount: number;
  overdueTaskCount: number;
};

export type MentorOverviewData = {
  analytics: MentorAnalyticsOverviewDTO;
  submittedProjects: MentorProjectHealthDTO[];
  reviewProjects: MentorProjectHealthDTO[];
  projectsToWatch: MentorProjectHealthDTO[];
};

const unfinishedStatuses = ['TODO', 'IN_PROGRESS', 'REVIEW'] as const;
const dateParts = (date: Date, timeZone: string): Record<string, string> =>
  Object.fromEntries(
    new Intl.DateTimeFormat('en-US', {
      timeZone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    })
      .formatToParts(date)
      .filter(part => part.type !== 'literal')
      .map(part => [part.type, part.value]),
  );

export const getAlmatyToday = (now = new Date()): string => {
  const parts = dateParts(now, 'Asia/Almaty');
  return `${parts.year}-${parts.month}-${parts.day}`;
};

export const shiftLocalDate = (value: string, days: number): string => {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) throw new Error('Expected an ISO local date');
  const [, year, month, day] = match;
  const date = new Date(Date.UTC(Number(year), Number(month) - 1, Number(day) + days, 12));
  return date.toISOString().slice(0, 10);
};

export const loadStudentOverview = async (signal: AbortSignal): Promise<StudentOverviewData> => {
  const today = getAlmatyToday();
  const yesterday = shiftLocalDate(today, -1);
  const [projectPage, completed, ...overdue] = await Promise.all([
    projectApi.list(0, {}, signal),
    taskApi.myTasks(0, { status: 'DONE' }, 1, 'deadline,asc', signal),
    ...unfinishedStatuses.map(status => taskApi.myTasks(0, { status, deadlineTo: yesterday }, 1, 'deadline,asc', signal)),
  ]);
  let projects = projectPage.content;
  if (projects.length === 0 && projectPage.totalElements > 0) {
    const lastPage = Math.max(0, projectPage.totalPages - 1);
    projects = (await projectApi.list(lastPage, {}, signal)).content;
    if (projects.length === 0) throw new Error('Student project pages changed while loading');
  }
  return {
    projects: projects.slice(0, 5),
    completedTaskCount: completed.totalElements,
    overdueTaskCount: overdue.reduce((total, page) => total + page.totalElements, 0),
  };
};

const byDeadline = (left: MentorProjectHealthDTO, right: MentorProjectHealthDTO): number =>
  left.deadline.localeCompare(right.deadline) || left.projectId - right.projectId;

export const loadMentorOverview = async (signal: AbortSignal): Promise<MentorOverviewData> => {
  const analytics = await mentorApi.analyticsOverview(signal);
  const sorted = [...analytics.projects].sort(byDeadline);
  const projectsToWatch = [...analytics.projects]
    .filter(project => project.riskReasons.length > 0 || project.status !== 'COMPLETED')
    .sort((left, right) => right.riskReasons.length - left.riskReasons.length || byDeadline(left, right))
    .slice(0, 8);
  return {
    analytics,
    submittedProjects: sorted.filter(project => project.status === 'SUBMITTED').slice(0, 5),
    reviewProjects: sorted.filter(project => project.status === 'REVIEW').slice(0, 5),
    projectsToWatch,
  };
};
