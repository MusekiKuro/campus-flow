import axios from 'axios';
import type {
  InviteRequest,
  MembershipDecisionRequest,
  MembershipRequestDTO,
  PageTeamCardDTO,
  TeamDTO,
  TeamDraft,
  TeamMemberDTO,
  TeamUpdateRequest,
} from 'app/shared/api/campusflow';

export const teamApi = {
  myTeams: async (): Promise<TeamDTO[]> => (await axios.get<TeamDTO[]>('api/teams')).data,
  create: async (draft: TeamDraft): Promise<TeamDTO> => (await axios.post<TeamDTO>('api/teams', draft)).data,
  detail: async (id: number): Promise<TeamDTO> => (await axios.get<TeamDTO>(`api/teams/${id}`)).data,
  update: async (id: number, draft: TeamUpdateRequest): Promise<TeamDTO> => (await axios.put<TeamDTO>(`api/teams/${id}`, draft)).data,
  catalog: async (page: number, search: string): Promise<PageTeamCardDTO> =>
    (await axios.get<PageTeamCardDTO>('api/team-catalog', { params: { page, size: 20, search: search.trim() || undefined } })).data,
  members: async (id: number): Promise<TeamMemberDTO[]> => (await axios.get<TeamMemberDTO[]>(`api/teams/${id}/members`)).data,
  async removeMember(teamId: number, userId: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/teams/${teamId}/members/${userId}`, { params: { expectedVersion } });
  },
  transferLeadership: async (teamId: number, successorId: number, expectedVersion: number): Promise<TeamDTO> =>
    (await axios.post<TeamDTO>(`api/teams/${teamId}/transfer-leadership`, { successorId, expectedVersion })).data,
  requests: async (teamId?: number): Promise<MembershipRequestDTO[]> =>
    (await axios.get<MembershipRequestDTO[]>('api/membership-requests', { params: { status: 'PENDING', teamId } })).data,
  requestHistory: async (teamId?: number): Promise<MembershipRequestDTO[]> =>
    (await axios.get<MembershipRequestDTO[]>('api/membership-requests', { params: { teamId } })).data,
  join: async (id: number): Promise<MembershipRequestDTO> => (await axios.post<MembershipRequestDTO>(`api/teams/${id}/join-requests`)).data,
  invite: async (id: number, draft: InviteRequest): Promise<MembershipRequestDTO> =>
    (await axios.post<MembershipRequestDTO>(`api/teams/${id}/invitations`, draft)).data,
  decide: async (id: number, draft: MembershipDecisionRequest): Promise<MembershipRequestDTO> =>
    (await axios.post<MembershipRequestDTO>(`api/membership-requests/${id}/decision`, draft)).data,
  cancel: async (id: number, expectedVersion: number): Promise<MembershipRequestDTO> =>
    (await axios.post<MembershipRequestDTO>(`api/membership-requests/${id}/cancel`, { expectedVersion })).data,
};
