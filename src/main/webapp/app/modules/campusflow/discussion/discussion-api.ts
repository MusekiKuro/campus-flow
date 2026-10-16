import axios from 'axios';
import type {
  CommentDTO,
  CommentRequest,
  CommentUpdateRequest,
  FeedbackRequest,
  MentorFeedbackDTO,
  ProblemFlagRequest,
  ProjectDTO,
} from 'app/shared/api/campusflow';

export const discussionApi = {
  comments: async (projectId: number, taskId?: number, signal?: AbortSignal): Promise<CommentDTO[]> =>
    (await axios.get<CommentDTO[]>('api/comments', { params: { projectId, ...(taskId === undefined ? {} : { taskId }) }, signal })).data,
  createComment: async (request: CommentRequest): Promise<CommentDTO> => (await axios.post<CommentDTO>('api/comments', request)).data,
  updateComment: async (id: number, request: CommentUpdateRequest): Promise<CommentDTO> =>
    (await axios.put<CommentDTO>(`api/comments/${id}`, request)).data,
  async deleteComment(id: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/comments/${id}`, { params: { expectedVersion } });
  },
  feedback: async (projectId: number, signal?: AbortSignal): Promise<MentorFeedbackDTO[]> =>
    (await axios.get<MentorFeedbackDTO[]>(`api/projects/${projectId}/feedback`, { signal })).data,
  createFeedback: async (projectId: number, request: FeedbackRequest): Promise<MentorFeedbackDTO> =>
    (await axios.post<MentorFeedbackDTO>(`api/projects/${projectId}/feedback`, request)).data,
  problemFlag: async (projectId: number, request: ProblemFlagRequest): Promise<ProjectDTO> =>
    (await axios.put<ProjectDTO>(`api/projects/${projectId}/problem-flag`, request)).data,
  project: async (projectId: number, signal?: AbortSignal): Promise<ProjectDTO> =>
    (await axios.get<ProjectDTO>(`api/projects/${projectId}`, { signal })).data,
};
