import axios from 'axios';
import type {
  CategoryDTO,
  EvaluationDTO,
  EvaluationRequest,
  PageProjectSummaryDTO,
  ProjectActionRequest,
  ProjectContributionsDTO,
  ProjectDTO,
  ProjectDefenseSheetDTO,
  ProjectDraft,
  ProjectFilter,
  ProjectHistoryDTO,
  ProjectMemberDTO,
  ProjectSummaryDTO,
  ProjectUpdateRequest,
  ReasonedProjectActionRequest,
  SubmissionMemberDTO,
  SubmissionReadinessDTO,
} from 'app/shared/api/campusflow';

export const projectApi = {
  list: async (page: number, filters: ProjectFilter = {}, signal?: AbortSignal): Promise<PageProjectSummaryDTO> =>
    (await axios.get<PageProjectSummaryDTO>('api/projects', { params: { page, size: 20, ...filters }, signal })).data,
  detail: async (id: number, signal?: AbortSignal): Promise<ProjectDTO> =>
    (await axios.get<ProjectDTO>(`api/projects/${id}`, { signal })).data,
  summary: async (id: number, signal?: AbortSignal): Promise<ProjectSummaryDTO> =>
    (await axios.get<ProjectSummaryDTO>(`api/projects/${id}/summary`, { signal })).data,
  create: async (draft: ProjectDraft): Promise<ProjectDTO> => (await axios.post<ProjectDTO>('api/projects', draft)).data,
  update: async (id: number, request: ProjectUpdateRequest): Promise<ProjectDTO> =>
    (await axios.put<ProjectDTO>(`api/projects/${id}`, request)).data,
  async remove(id: number, expectedVersion: number, reason?: string): Promise<void> {
    await axios.delete(`api/projects/${id}`, { params: { expectedVersion, ...(reason ? { reason } : {}) } });
  },
  categories: async (signal?: AbortSignal): Promise<CategoryDTO[]> =>
    (await axios.get<CategoryDTO[]>('api/categories', { params: { active: true }, signal })).data,
  action: async (id: number, action: 'submit' | 'withdraw' | 'revise' | 'start', request: ProjectActionRequest): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/actions/${action}`, request)).data,
  members: async (id: number, signal?: AbortSignal): Promise<ProjectMemberDTO[]> =>
    (await axios.get<ProjectMemberDTO[]>(`api/projects/${id}/members`, { signal })).data,
  addMember: async (id: number, userId: number, expectedVersion: number): Promise<ProjectMemberDTO> =>
    (await axios.post<ProjectMemberDTO>(`api/projects/${id}/members`, { userId, expectedVersion })).data,
  async removeMember(id: number, userId: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/projects/${id}/members/${userId}`, { params: { expectedVersion } });
  },
  history: async (id: number): Promise<ProjectHistoryDTO[]> => (await axios.get<ProjectHistoryDTO[]>(`api/projects/${id}/history`)).data,
  readiness: async (id: number, signal?: AbortSignal): Promise<SubmissionReadinessDTO> =>
    (await axios.get<SubmissionReadinessDTO>(`api/projects/${id}/readiness`, { signal })).data,
  submissionMembers: async (id: number, signal?: AbortSignal): Promise<SubmissionMemberDTO[]> =>
    (await axios.get<SubmissionMemberDTO[]>(`api/projects/${id}/submission-members`, { signal })).data,
  finalSubmit: async (id: number, expectedVersion: number): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/final-review/submit`, { expectedVersion })).data,
  evaluation: async (id: number, signal?: AbortSignal): Promise<EvaluationDTO> =>
    (await axios.get<EvaluationDTO>(`api/projects/${id}/evaluation`, { signal })).data,
  returnForChanges: async (id: number, request: ReasonedProjectActionRequest, signal?: AbortSignal): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/final-review/return`, request, { signal })).data,
  acceptAndEvaluate: async (id: number, request: EvaluationRequest, signal?: AbortSignal): Promise<EvaluationDTO> =>
    (await axios.post<EvaluationDTO>(`api/projects/${id}/final-review/accept`, request, { signal })).data,
  contributions: async (id: number, signal?: AbortSignal): Promise<ProjectContributionsDTO> =>
    (await axios.get<ProjectContributionsDTO>(`api/projects/${id}/analytics/contributions`, { signal })).data,
  defenseSheet: async (id: number, signal?: AbortSignal): Promise<ProjectDefenseSheetDTO> =>
    (await axios.get<ProjectDefenseSheetDTO>(`api/projects/${id}/defense-sheet`, { signal })).data,
};
