import type { ProjectDTO, ProjectStatus, TaskDTO, TaskStatus } from 'app/shared/api/campusflow';
import type { TaskAction } from './task-api';

const writableProjects: ProjectStatus[] = ['DRAFT', 'APPROVED', 'IN_PROGRESS'];
const editableStatuses: TaskStatus[] = ['TODO', 'IN_PROGRESS'];

export const canEditTaskFields = (project: ProjectDTO, task: TaskDTO, canWrite: boolean): boolean =>
  canWrite && writableProjects.includes(project.status) && editableStatuses.includes(task.status);

export const canDeleteTask = (project: ProjectDTO, task: TaskDTO, canWrite: boolean, isLeader: boolean, accountId: number): boolean =>
  canWrite &&
  writableProjects.includes(project.status) &&
  editableStatuses.includes(task.status) &&
  (isLeader || (task.status === 'TODO' && task.createdByUserId === accountId));

export const taskActionsFor = (project: ProjectDTO, task: TaskDTO, accountId: number, isLeader: boolean): TaskAction[] => {
  if (project.status !== 'IN_PROGRESS') return [];
  const isAssignee = task.assignee.id === accountId;
  if (task.status === 'TODO') return isLeader || isAssignee ? ['start'] : [];
  if (task.status === 'IN_PROGRESS') return isLeader || isAssignee ? ['submit-review'] : [];
  if (task.status === 'REVIEW') return isLeader ? ['approve', 'return'] : [];
  return isLeader ? ['reopen'] : [];
};
