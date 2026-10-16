import axios from 'axios';
import type {
  AdminUserCreateRequestWritable,
  AdminUserDTO,
  AdminUserUpdateRequest,
  CategoryDTO,
  CategoryDraft,
  CategoryUpdateRequest,
  GlobalRole,
  PageAdminUserDTO,
  TeamDTO,
  TeamMemberDTO,
} from 'app/shared/api/campusflow';

export type UserFilters = { role?: GlobalRole; enabled?: boolean };

export const adminApi = {
  teams: async (search = '', signal?: AbortSignal): Promise<TeamDTO[]> =>
    (await axios.get<TeamDTO[]>('api/admin/teams', { params: { search: search.trim() || undefined }, signal })).data,
  teamMembers: async (teamId: number, signal?: AbortSignal): Promise<TeamMemberDTO[]> =>
    (await axios.get<TeamMemberDTO[]>(`api/teams/${teamId}/members`, { signal })).data,
  closeTeam: async (teamId: number, expectedVersion: number): Promise<TeamDTO> =>
    (await axios.post<TeamDTO>(`api/admin/teams/${teamId}/close`, { expectedVersion })).data,
  users: async (page: number, filters: UserFilters): Promise<PageAdminUserDTO> =>
    (await axios.get<PageAdminUserDTO>('api/admin/users', { params: { page, size: 20, ...filters } })).data,
  user: async (id: number): Promise<AdminUserDTO> => (await axios.get<AdminUserDTO>(`api/admin/users/${id}`)).data,
  createUser: async (draft: AdminUserCreateRequestWritable): Promise<AdminUserDTO> =>
    (await axios.post<AdminUserDTO>('api/admin/users', draft)).data,
  updateUser: async (id: number, draft: AdminUserUpdateRequest): Promise<AdminUserDTO> =>
    (await axios.put<AdminUserDTO>(`api/admin/users/${id}`, draft)).data,
  async deleteUser(id: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/admin/users/${id}`, { params: { expectedVersion } });
  },
  categories: async (active?: boolean): Promise<CategoryDTO[]> =>
    (await axios.get<CategoryDTO[]>('api/categories', { params: active === undefined ? {} : { active } })).data,
  category: async (id: number): Promise<CategoryDTO> => (await axios.get<CategoryDTO>(`api/categories/${id}`)).data,
  createCategory: async (draft: CategoryDraft): Promise<CategoryDTO> => (await axios.post<CategoryDTO>('api/categories', draft)).data,
  updateCategory: async (id: number, draft: CategoryUpdateRequest): Promise<CategoryDTO> =>
    (await axios.put<CategoryDTO>(`api/categories/${id}`, draft)).data,
  async deleteCategory(id: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/categories/${id}`, { params: { expectedVersion } });
  },
};
