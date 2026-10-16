import type { MentorDashboardDTO, PageProjectSummaryDTO, ProjectSummaryDTO, ProjectDTO } from 'app/shared/api/campusflow';
import { mentorApi } from '../mentor/mentor-api';
import { projectApi } from '../projects/project-api';
import { taskApi } from '../tasks/task-api';

export type StudentOverviewData = {
  projects: ProjectSummaryDTO[];
  completedTaskCount: number;
  overdueTaskCount: number;
};

export type MentorProjectRow = {
  summary: ProjectSummaryDTO;
  problemFlag: boolean;
};

export type MentorOverviewData = {
  submittedProjects: ProjectSummaryDTO[];
  reviewProjects: ProjectSummaryDTO[];
  projectsToWatch: MentorProjectRow[];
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

const mapInBatches = async <T, R>(items: T[], batchSize: number, load: (item: T) => Promise<R>): Promise<R[]> => {
  const result: R[] = [];
  for (let index = 0; index < items.length; index += batchSize) {
    result.push(...(await Promise.all(items.slice(index, index + batchSize).map(load))));
  }
  return result;
};

const loadAllMentorProjects = async (signal: AbortSignal): Promise<ProjectSummaryDTO[]> => {
  const first: PageProjectSummaryDTO = await mentorApi.listProjects(0, {}, signal);
  const pages = Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, index) => index + 1);
  const remaining = await mapInBatches(pages, 4, page => mentorApi.listProjects(page, {}, signal));
  const projects = [first, ...remaining].flatMap(result => result.content);
  if (projects.length !== first.totalElements) throw new Error('Mentor project pages changed while loading');
  return projects;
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

const loadProjectDetails = async (projects: ProjectSummaryDTO[], signal: AbortSignal, details: Map<number, ProjectDTO>): Promise<void> => {
  const missing = projects.filter(project => !details.has(project.id));
  const loaded = await mapInBatches(missing, 4, project => projectApi.detail(project.id, signal));
  loaded.forEach(detail => details.set(detail.id, detail));
};

export const loadMentorOverview = async (data: MentorDashboardDTO, signal: AbortSignal): Promise<MentorOverviewData> => {
  const summaries = await loadAllMentorProjects(signal);
  const byDeadline = [...summaries]
    .filter(project => project.status !== 'COMPLETED')
    .sort((left, right) => left.deadline.localeCompare(right.deadline) || left.id - right.id);
  const dueProjects = byDeadline.slice(0, 5);
  const details = new Map<number, ProjectDTO>();
  const flagged: ProjectSummaryDTO[] = [];
  if (data.problemCount > 0) {
    const targetFlags = Math.min(data.problemCount, 5);
    for (let index = 0; index < summaries.length && flagged.length < targetFlags; index += 4) {
      const batch = summaries.slice(index, index + 4);
      await loadProjectDetails(batch, signal, details);
      batch.forEach(project => {
        if (
          flagged.length < targetFlags &&
          details.get(project.id)?.problemFlag &&
          !flagged.some(flaggedProject => flaggedProject.id === project.id)
        ) {
          flagged.push(project);
        }
      });
    }
    if (flagged.length < targetFlags) throw new Error('Problem project count did not match the assigned project list');
  }
  const projectsToWatch = [...dueProjects, ...flagged.filter(flaggedProject => !dueProjects.some(due => due.id === flaggedProject.id))].map(
    summary => ({ summary, problemFlag: details.get(summary.id)?.problemFlag ?? false }),
  );
  return {
    submittedProjects: byDeadline.filter(project => project.status === 'SUBMITTED').slice(0, 5),
    reviewProjects: byDeadline.filter(project => project.status === 'REVIEW').slice(0, 5),
    projectsToWatch,
  };
};
