import axios from 'axios';
import type {
  CategoryDTO,
  Locale,
  MentorAnalyticsOverviewDTO,
  MentorPipelineAnalyticsDTO,
  MentorRubricAnalyticsDTO,
  PageProjectSummaryDTO,
  ProjectActionRequest,
  ProjectDTO,
  ProjectFilter,
  ReasonedProjectActionRequest,
} from 'app/shared/api/campusflow';
import { downloadCsvExport } from '../shared/csv-export';

export const mentorApi = {
  listProjects: async (page: number, filters: ProjectFilter, signal?: AbortSignal): Promise<PageProjectSummaryDTO> =>
    (await axios.get<PageProjectSummaryDTO>('api/projects', { params: { page, size: 20, ...filters }, signal })).data,
  detail: async (id: number, signal?: AbortSignal): Promise<ProjectDTO> =>
    (await axios.get<ProjectDTO>(`api/projects/${id}`, { signal })).data,
  approve: async (id: number, request: ProjectActionRequest): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/actions/approve`, request)).data,
  reject: async (id: number, request: ReasonedProjectActionRequest): Promise<ProjectDTO> =>
    (await axios.post<ProjectDTO>(`api/projects/${id}/actions/reject`, request)).data,
  analyticsOverview: async (signal?: AbortSignal, mentorId?: number): Promise<MentorAnalyticsOverviewDTO> =>
    (
      await axios.get<MentorAnalyticsOverviewDTO>('api/mentor/analytics/overview', {
        params: mentorId !== undefined ? { mentorId } : undefined,
        signal,
      })
    ).data,
  analyticsVelocity: async (weeks = 8, signal?: AbortSignal, mentorId?: number): Promise<MentorPipelineAnalyticsDTO> =>
    (
      await axios.get<MentorPipelineAnalyticsDTO>('api/mentor/analytics/velocity', {
        params: mentorId !== undefined ? { weeks, mentorId } : { weeks },
        signal,
      })
    ).data,
  analyticsEvaluations: async (categoryId?: number, signal?: AbortSignal, mentorId?: number): Promise<MentorRubricAnalyticsDTO> =>
    (
      await axios.get<MentorRubricAnalyticsDTO>('api/mentor/analytics/evaluations', {
        params: categoryId !== undefined || mentorId !== undefined ? { categoryId, mentorId } : undefined,
        signal,
      })
    ).data,
  categories: async (signal?: AbortSignal): Promise<CategoryDTO[]> =>
    (await axios.get<CategoryDTO[]>('api/categories', { params: { active: true }, signal })).data,
  exportGradesCsv: async (lang: Locale): Promise<void> =>
    downloadCsvExport('api/mentor/exports/grades.csv', { lang }, `mentor-grades-${lang}.csv`),
};
