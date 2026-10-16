import type { GlobalRole, MilestoneDTO, MilestoneStatus, ProjectDTO } from 'app/shared/api/campusflow';
import type { MilestoneAction } from './milestone-api';

const editableProjectStatuses = ['DRAFT', 'APPROVED', 'IN_PROGRESS'] as const;

export const canManageMilestones = (project: ProjectDTO, role: GlobalRole, isLeader: boolean): boolean =>
  role === 'STUDENT' && isLeader && editableProjectStatuses.includes(project.status as (typeof editableProjectStatuses)[number]);

export const milestoneActionFor = (
  project: ProjectDTO,
  role: GlobalRole,
  isLeader: boolean,
  milestone: MilestoneDTO,
): MilestoneAction | undefined => {
  if (role !== 'STUDENT' || !isLeader || project.status !== 'IN_PROGRESS') return undefined;
  if (milestone.status === 'NOT_STARTED') return 'start';
  if (milestone.status === 'IN_PROGRESS') return 'complete';
  if (milestone.status === 'COMPLETED') return 'reopen';
  return undefined;
};

export const canMentorCheck = (
  project: ProjectDTO,
  role: GlobalRole,
  accountId: number | undefined,
  milestone: Pick<MilestoneDTO, 'status'>,
): boolean =>
  role === 'MENTOR' &&
  Number.isSafeInteger(accountId) &&
  project.mentorId === accountId &&
  project.status === 'IN_PROGRESS' &&
  milestone.status === 'COMPLETED';

export const milestoneStatusAfter = (action: MilestoneAction): MilestoneStatus => {
  if (action === 'start' || action === 'reopen') return 'IN_PROGRESS';
  return 'COMPLETED';
};
