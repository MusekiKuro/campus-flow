import { describe, expect, it } from 'vitest';
import type { CommentDTO, ProjectDTO } from 'app/shared/api/campusflow';
import { canCreateComment, canCreateFeedback, canManageProblemFlag, commentPermissions } from './discussion-policy';

const project = (status: ProjectDTO['status'] = 'IN_PROGRESS'): ProjectDTO => ({
  id: 7,
  teamId: 3,
  categoryId: 4,
  mentorId: 22,
  title: 'Field study',
  description: 'Research',
  status,
  startDate: '2026-10-12',
  deadline: '2026-10-30',
  createdByUserId: 11,
  problemFlag: false,
  submissionNumber: 0,
  version: 4,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
});

const comment = (authorId: number): CommentDTO => ({
  id: 31,
  projectId: 7,
  author: { id: authorId, firstName: 'A', lastName: 'B' },
  text: 'A comment',
  version: 2,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
});

describe('discussion permissions follow the current project state and actor', () => {
  it('allows a student who passed the scoped read to comment, while blocking admins and unassigned mentors', () => {
    expect(canCreateComment('STUDENT', 11, project(), true)).toBe(true);
    expect(canCreateComment('ADMIN', 1, project(), true)).toBe(false);
    expect(canCreateComment('MENTOR', 23, project(), true)).toBe(false);
    expect(canCreateComment('MENTOR', 22, project(), true)).toBe(true);
    expect(canCreateComment('STUDENT', 11, project(), false)).toBe(false);
    expect(canCreateComment('STUDENT', 11, project('COMPLETED'), true)).toBe(false);
  });

  it('keeps author editing and admin moderation distinct, with moderation closed in REVIEW', () => {
    expect(commentPermissions('STUDENT', 11, project(), comment(11))).toEqual({ edit: true, delete: true });
    expect(commentPermissions('STUDENT', 11, project(), comment(12))).toEqual({ edit: false, delete: false });
    expect(commentPermissions('ADMIN', 1, project(), comment(12))).toEqual({ edit: false, delete: true });
    expect(commentPermissions('ADMIN', 1, project(), comment(1))).toEqual({ edit: false, delete: false });
    expect(commentPermissions('ADMIN', 1, project('REVIEW'), comment(12))).toEqual({ edit: false, delete: false });
    expect(commentPermissions('STUDENT', 11, project('COMPLETED'), comment(11))).toEqual({ edit: false, delete: false });
  });

  it('restricts independent feedback and problem flags to the current mentor until completion', () => {
    expect(canCreateFeedback('MENTOR', 22, project())).toBe(true);
    expect(canCreateFeedback('MENTOR', 22, project('REVIEW'))).toBe(true);
    expect(canManageProblemFlag('MENTOR', 22, project('REVIEW'))).toBe(true);
    expect(canCreateFeedback('ADMIN', 22, project())).toBe(false);
    expect(canManageProblemFlag('MENTOR', 23, project())).toBe(false);
    expect(canCreateFeedback('MENTOR', 22, project('COMPLETED'))).toBe(false);
    expect(canManageProblemFlag('MENTOR', 22, project('COMPLETED'))).toBe(false);
  });
});
