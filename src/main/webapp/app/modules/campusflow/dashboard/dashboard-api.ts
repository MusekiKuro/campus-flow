import axios from 'axios';
import type { DashboardDTO } from 'app/shared/api/campusflow';

export const dashboardApi = {
  get: async (signal?: AbortSignal): Promise<DashboardDTO> => (await axios.get<DashboardDTO>('api/dashboard', { signal })).data,
};
