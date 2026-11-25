import axios from 'axios';
import type {
  MentorAnalyticsOverviewDTO,
  MentorPipelineAnalyticsDTO,
  PageProjectSummaryDTO,
  ProjectActionRequest,
  ProjectDTO,
  ProjectFilter,
  ReasonedProjectActionRequest,
} from 'app/shared/api/campusflow';

export const mentorApi = {
  listProjects: async (page: number, filters: ProjectFilter, signal?: AbortSignal): Promise<PageProjectSummaryDTO> =>
    (await axios.get<PageProjectSummaryDTO>('api/projects', { params: { page, size: 20, ...filters }, signal })).data,
  detail: async (id: number, signal?: AbortSignal): Promise<ProjectDTO> =>
    (await axios.get<ProjectDTO>(`api/projects/${id}`, { signal })).data,
  approve: async (id: number, request: ProjectActionRequest): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/actions/approve`, request)).data,
  reject: async (id: number, request: ReasonedProjectActionRequest): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/actions/reject`, request)).data,
  analyticsOverview: async (signal?: AbortSignal): Promise<MentorAnalyticsOverviewDTO> =>
    (await axios.get<MentorAnalyticsOverviewDTO>('api/mentor/analytics/overview', { signal })).data,
  analyticsVelocity: async (weeks = 8, signal?: AbortSignal): Promise<MentorPipelineAnalyticsDTO> =>
    (await axios.get<MentorPipelineAnalyticsDTO>('api/mentor/analytics/velocity', { params: { weeks }, signal })).data,
};
