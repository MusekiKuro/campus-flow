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
import { ALL_TIME, periodParams, type PeriodSelection } from '../shared/analytics-period';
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
  analyticsOverview: async (
    signal?: AbortSignal,
    selection: PeriodSelection = ALL_TIME,
    mentorId?: number,
  ): Promise<MentorAnalyticsOverviewDTO> =>
    (
      await axios.get<MentorAnalyticsOverviewDTO>('api/mentor/analytics/overview', {
        params: { ...(mentorId !== undefined ? { mentorId } : {}), ...periodParams(selection) },
        signal,
      })
    ).data,
  analyticsVelocity: async (
    weeks = 8,
    signal?: AbortSignal,
    selection: PeriodSelection = ALL_TIME,
    mentorId?: number,
  ): Promise<MentorPipelineAnalyticsDTO> =>
    (
      await axios.get<MentorPipelineAnalyticsDTO>('api/mentor/analytics/velocity', {
        params: { weeks, ...(mentorId !== undefined ? { mentorId } : {}), ...periodParams(selection) },
        signal,
      })
    ).data,
  analyticsEvaluations: async (
    categoryId?: number,
    signal?: AbortSignal,
    selection: PeriodSelection = ALL_TIME,
    mentorId?: number,
  ): Promise<MentorRubricAnalyticsDTO> =>
    (
      await axios.get<MentorRubricAnalyticsDTO>('api/mentor/analytics/evaluations', {
        params: {
          ...(categoryId !== undefined ? { categoryId } : {}),
          ...(mentorId !== undefined ? { mentorId } : {}),
          ...periodParams(selection),
        },
        signal,
      })
    ).data,
  categories: async (signal?: AbortSignal): Promise<CategoryDTO[]> =>
    (await axios.get<CategoryDTO[]>('api/categories', { params: { active: true }, signal })).data,
  exportGradesCsv: async (lang: Locale): Promise<void> =>
    downloadCsvExport('api/mentor/exports/grades.csv', { lang }, `mentor-grades-${lang}.csv`),
  exportAnalyticsCsv: async (selection: PeriodSelection, lang: Locale, mentorId?: number): Promise<void> =>
    downloadCsvExport(
      'api/mentor/exports/analytics.csv',
      { ...(mentorId !== undefined ? { mentorId } : {}), ...periodParams(selection), lang },
      `mentor-analytics${selection.from && selection.to ? `-${selection.from}_${selection.to}` : ''}-${lang}.csv`,
    ),
};
