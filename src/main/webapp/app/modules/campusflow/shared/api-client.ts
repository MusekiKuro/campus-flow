import axios from 'axios';
import type {
  AccountDTO,
  LoginRequest,
  LoginResult,
  NotificationDTO,
  PageNotificationDTO,
  ProfileRequest,
  RegisterRequest,
} from 'app/shared/api/campusflow';

export type RequestState = 'loading' | 'empty' | 'ready' | 'error' | 'denied' | 'conflict' | 'expired' | 'unknown';

export const requestState = (error: unknown, writing = false): RequestState => {
  if (!axios.isAxiosError(error)) return writing ? 'unknown' : 'error';
  const status = error.response?.status;
  if (status === 401) return 'expired';
  if (status === 403 || status === 404) return 'denied';
  if (status === 409) return 'conflict';
  if (writing && (!status || status >= 500)) return 'unknown';
  return 'error';
};

export const campusApi = {
  login: async (request: LoginRequest & { password: string }): Promise<LoginResult> =>
    (await axios.post<LoginResult>('api/auth/login', request)).data,
  register: async (request: RegisterRequest & { password: string }): Promise<AccountDTO> =>
    (await axios.post<AccountDTO>('api/auth/register', request)).data,
  async logout(): Promise<void> {
    await axios.post('api/auth/logout');
  },
  account: async (): Promise<AccountDTO> => (await axios.get<AccountDTO>('api/account')).data,
  updateAccount: async (request: ProfileRequest): Promise<AccountDTO> => (await axios.put<AccountDTO>('api/account', request)).data,
  notifications: async (page = 0, options: { unreadOnly?: boolean; signal?: AbortSignal } = {}): Promise<PageNotificationDTO> =>
    (
      await axios.get<PageNotificationDTO>('api/notifications', {
        params: { page, size: 20, unreadOnly: options.unreadOnly ? true : undefined },
        signal: options.signal,
      })
    ).data,
  markRead: async (id: number, version: number, signal?: AbortSignal): Promise<NotificationDTO> =>
    (await axios.post<NotificationDTO>(`api/notifications/${id}/read`, { expectedVersion: version }, { signal })).data,
};

export const validPassword = (value: string): boolean =>
  Array.from(value).length >= 4 && Array.from(value).length <= 100 && new TextEncoder().encode(value).length <= 72;
