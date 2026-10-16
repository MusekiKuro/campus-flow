import axios from 'axios';
import type {
  MilestoneActionRequest,
  MilestoneChangeRequest,
  MilestoneCheckRequest,
  MilestoneDTO,
  MilestoneDraft,
  MilestoneReopenRequest,
} from 'app/shared/api/campusflow';

export type MilestoneAction = 'start' | 'complete' | 'reopen';

export const milestoneApi = {
  list: async (projectId: number, signal?: AbortSignal): Promise<MilestoneDTO[]> =>
    (await axios.get<MilestoneDTO[]>('api/milestones', { params: { projectId }, signal })).data,
  get: async (id: number, signal?: AbortSignal): Promise<MilestoneDTO> =>
    (await axios.get<MilestoneDTO>(`api/milestones/${id}`, { signal })).data,
  create: async (draft: MilestoneDraft): Promise<MilestoneDTO> => (await axios.post<MilestoneDTO>('api/milestones', draft)).data,
  update: async (id: number, request: MilestoneChangeRequest): Promise<MilestoneDTO> =>
    (await axios.put<MilestoneDTO>(`api/milestones/${id}`, request)).data,
  async remove(id: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/milestones/${id}`, { params: { expectedVersion } });
  },
  action: async (id: number, action: MilestoneAction, request: MilestoneActionRequest | MilestoneReopenRequest): Promise<MilestoneDTO> =>
    (await axios.post<MilestoneDTO>(`api/milestones/${id}/actions/${action}`, request)).data,
  check: async (id: number, request: MilestoneCheckRequest): Promise<MilestoneDTO> =>
    (await axios.post<MilestoneDTO>(`api/milestones/${id}/check`, request)).data,
};
