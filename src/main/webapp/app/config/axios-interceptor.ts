import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios';

import { getAuthSessionIdentity, isAuthSessionIdentityCurrent, type AuthSessionIdentity } from 'app/shared/reducers/auth-session';

const TIMEOUT = 1 * 60 * 1000;
axios.defaults.timeout = TIMEOUT;
axios.defaults.baseURL = SERVER_API_URL;

type SessionAwareRequestConfig = InternalAxiosRequestConfig & {
  __campusFlowAuthSession?: AuthSessionIdentity;
};

const setupAxiosInterceptors = onUnauthenticated => {
  const onRequestSuccess = config => {
    const sessionIdentity = getAuthSessionIdentity();
    (config as SessionAwareRequestConfig).__campusFlowAuthSession = sessionIdentity;
    const token = sessionIdentity.token;
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  };
  const onResponseSuccess = response => response;
  const onResponseError = (err: AxiosError) => {
    const status = err.status ?? err.response?.status ?? 0;
    const requestUrl = err.config?.url || '';
    const sessionIdentity = (err.config as SessionAwareRequestConfig | undefined)?.__campusFlowAuthSession;
    const isCredentialOperation = requestUrl.includes('api/auth/login') || requestUrl.includes('api/auth/logout');
    if (status === 401 && !isCredentialOperation && sessionIdentity?.token && isAuthSessionIdentityCurrent(sessionIdentity)) {
      onUnauthenticated();
    }
    return Promise.reject(err);
  };
  axios.interceptors.request.use(onRequestSuccess);
  axios.interceptors.response.use(onResponseSuccess, onResponseError);
};

export default setupAxiosInterceptors;
