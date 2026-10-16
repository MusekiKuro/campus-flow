import type { CommentDTO, GlobalRole, ProjectDTO } from 'app/shared/api/campusflow';

const mutable = (project: ProjectDTO): boolean => project.status !== 'COMPLETED';
const currentMentor = (role: GlobalRole, accountId: number | undefined, project: ProjectDTO): boolean =>
  role === 'MENTOR' && accountId !== undefined && project.mentorId === accountId;

export const canCreateComment = (role: GlobalRole, accountId: number | undefined, project: ProjectDTO, scopedReadReady: boolean): boolean =>
  scopedReadReady && mutable(project) && (role === 'STUDENT' || currentMentor(role, accountId, project));

export const commentPermissions = (
  role: GlobalRole,
  accountId: number | undefined,
  project: ProjectDTO,
  comment: CommentDTO,
): { edit: boolean; delete: boolean } => {
  if (!mutable(project) || accountId === undefined) return { edit: false, delete: false };
  const isAuthor = role !== 'ADMIN' && comment.author.id === accountId;
  const canModerate = role === 'ADMIN' && comment.author.id !== accountId && project.status !== 'REVIEW';
  return { edit: isAuthor, delete: isAuthor || canModerate };
};

export const canCreateFeedback = (role: GlobalRole, accountId: number | undefined, project: ProjectDTO): boolean =>
  mutable(project) && currentMentor(role, accountId, project);

export const canManageProblemFlag = (role: GlobalRole, accountId: number | undefined, project: ProjectDTO): boolean =>
  mutable(project) && currentMentor(role, accountId, project);
