import axios from 'axios';
import type {
  PageShowcaseProjectDTO,
  ShowcaseCategoryDTO,
  ShowcaseConsentRequest,
  ShowcaseManagementDTO,
  ShowcaseProjectDTO,
  ShowcaseRecommendRequest,
} from 'app/shared/api/campusflow';

/**
 * Public catalogue requests use a dedicated client without the session interceptors: they never send a bearer token,
 * so a stale session cannot turn an anonymous read into a 401 or trigger a sign-out.
 */
const publicClient = () => axios.create({ baseURL: axios.defaults.baseURL, timeout: 30_000 });

export type ShowcaseQuery = { page: number; size?: number; categoryId?: number; q?: string };

/** Accepts only absolute https links; anything else (javascript:, data:, http:) is never rendered as a link. */
export const safeDemoUrl = (value: string | undefined | null): string | undefined => {
  if (!value || !value.startsWith('https://')) return undefined;
  try {
    const url = new URL(value);
    return url.protocol === 'https:' && !url.username && !url.password && url.hostname ? url.href : undefined;
  } catch {
    return undefined;
  }
};

export const showcaseApi = {
  list: async (query: ShowcaseQuery, signal?: AbortSignal): Promise<PageShowcaseProjectDTO> =>
    (
      await publicClient().get<PageShowcaseProjectDTO>('api/public/showcase', {
        params: { page: query.page, size: query.size ?? 12, categoryId: query.categoryId, q: query.q || undefined },
        signal,
      })
    ).data,
  categories: async (signal?: AbortSignal): Promise<ShowcaseCategoryDTO[]> =>
    (await publicClient().get<ShowcaseCategoryDTO[]>('api/public/showcase/categories', { signal })).data,
  detail: async (id: number, signal?: AbortSignal): Promise<ShowcaseProjectDTO> =>
    (await publicClient().get<ShowcaseProjectDTO>(`api/public/showcase/${id}`, { signal })).data,
  management: async (projectId: number, signal?: AbortSignal): Promise<ShowcaseManagementDTO> =>
    (await axios.get<ShowcaseManagementDTO>(`api/projects/${projectId}/showcase`, { signal })).data,
  recommend: async (projectId: number, request: ShowcaseRecommendRequest): Promise<ShowcaseManagementDTO> =>
    (await axios.post<ShowcaseManagementDTO>(`api/projects/${projectId}/showcase/recommend`, request)).data,
  consent: async (projectId: number, request: ShowcaseConsentRequest): Promise<ShowcaseManagementDTO> =>
    (await axios.post<ShowcaseManagementDTO>(`api/projects/${projectId}/showcase/consent`, request)).data,
  publish: async (projectId: number, expectedVersion: number): Promise<ShowcaseManagementDTO> =>
    (await axios.post<ShowcaseManagementDTO>(`api/projects/${projectId}/showcase/publish`, { expectedVersion })).data,
  hide: async (projectId: number, expectedVersion: number): Promise<ShowcaseManagementDTO> =>
    (await axios.post<ShowcaseManagementDTO>(`api/projects/${projectId}/showcase/hide`, { expectedVersion })).data,
};
