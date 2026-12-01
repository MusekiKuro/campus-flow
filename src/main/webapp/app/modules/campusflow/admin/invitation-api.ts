import axios from 'axios';
import type {
  GlobalRole,
  InvitationBatchResult,
  InvitationCreateRequest,
  InvitationDTO,
  InvitationIssuedDTO,
  InvitationPreviewDTO,
  InvitationStatus,
  Locale,
  PageInvitationDTO,
} from 'app/shared/api/campusflow';

export const invitationApi = {
  list: async (page: number, status?: InvitationStatus): Promise<PageInvitationDTO> =>
    (await axios.get<PageInvitationDTO>('api/admin/invitations', { params: { page, size: 20, status } })).data,
  create: async (request: InvitationCreateRequest): Promise<InvitationIssuedDTO> =>
    (await axios.post<InvitationIssuedDTO>('api/admin/invitations', request)).data,
  createBatch: async (emails: string[], role: GlobalRole, preferredLocale: Locale): Promise<InvitationBatchResult> =>
    (await axios.post<InvitationBatchResult>('api/admin/invitations/batch', { emails, role, preferredLocale })).data,
  revoke: async (id: number): Promise<InvitationDTO> => (await axios.post<InvitationDTO>(`api/admin/invitations/${id}/revoke`)).data,
  resend: async (id: number): Promise<InvitationIssuedDTO> =>
    (await axios.post<InvitationIssuedDTO>(`api/admin/invitations/${id}/resend`)).data,
  /** Public: the token travels in a header so it never appears in a URL. */
  preview: async (token: string): Promise<InvitationPreviewDTO> =>
    (await axios.get<InvitationPreviewDTO>('api/auth/invitation', { headers: { 'X-Invitation-Token': token } })).data,
};

/** One address per line (commas and semicolons also separate); blanks dropped. */
export const parseEmailLines = (text: string): string[] =>
  text
    .split(/[\r\n,;]+/)
    .map(item => item.trim())
    .filter(Boolean);
