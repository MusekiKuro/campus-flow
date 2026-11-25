import axios from 'axios';
import type {
  AdminUserDTO,
  Locale,
  MentorAssignmentRequest,
  PageAdminUserDTO,
  PageProjectSummaryDTO,
  ProjectFilter,
  ProjectStatus,
  ProjectSummaryDTO,
} from 'app/shared/api/campusflow';
import { downloadCsvExport } from '../shared/csv-export';

export const projectAssignmentApi = {
  listProjects: async (page: number, filters: ProjectFilter, signal?: AbortSignal): Promise<PageProjectSummaryDTO> =>
    (await axios.get<PageProjectSummaryDTO>('api/projects', { params: { page, size: 20, ...filters }, signal })).data,
  listMentors: async (page: number, signal?: AbortSignal): Promise<PageAdminUserDTO> =>
    (
      await axios.get<PageAdminUserDTO>('api/admin/users', {
        params: { page, size: 100, role: 'MENTOR', enabled: true },
        signal,
      })
    ).data,
  summary: async (id: number, signal?: AbortSignal): Promise<ProjectSummaryDTO> =>
    (await axios.get<ProjectSummaryDTO>(`api/projects/${id}/summary`, { signal })).data,
  assign: async (id: number, request: MentorAssignmentRequest): Promise<ProjectSummaryDTO> =>
    (await axios.put<ProjectSummaryDTO>(`api/projects/${id}/mentor`, request)).data,
  user: async (id: number, signal?: AbortSignal): Promise<AdminUserDTO> =>
    (await axios.get<AdminUserDTO>(`api/admin/users/${id}`, { signal })).data,
  exportGradesCsv: async (lang: Locale, filters?: { status?: ProjectStatus | ''; categoryId?: number; mentorId?: number }): Promise<void> =>
    downloadCsvExport(
      'api/admin/exports/grades.csv',
      {
        lang,
        status: filters?.status || undefined,
        categoryId: filters?.categoryId,
        mentorId: filters?.mentorId,
      },
      `admin-grades-${lang}.csv`,
    ),
};
