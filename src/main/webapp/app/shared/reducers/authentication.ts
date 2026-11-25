import { Storage } from 'react-jhipster';
import { createAction, createAsyncThunk, createSlice } from '@reduxjs/toolkit';
import axios from 'axios';
import { AppThunk } from 'app/config/store';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import type { AccountDTO, LoginRequest, LoginResult } from 'app/shared/api/campusflow';
import { campusApi } from 'app/modules/campusflow/shared/api-client';
import { draftState } from 'app/modules/campusflow/shared/draft-state';
import { setLocale } from 'app/shared/reducers/locale';
import { advanceAuthSessionEpoch, getAuthSessionEpoch, isAuthSessionCurrent } from './auth-session';

export { getAuthSessionEpoch, isAuthSessionCurrent };

export const initialState = {
  loading: false,
  isAuthenticated: false,
  loginSuccess: false,
  loginError: false,
  showModalLogin: false,
  account: {} as Partial<AccountDTO>,
  errorMessage: null as string | null,
  redirectMessage: null as string | null,
  sessionHasBeenFetched: false,
  logoutUrl: null as string | null,
  currentAccountRequestId: null as string | null,
};
export type AuthenticationState = Readonly<typeof initialState>;

export const clearAuthToken = () => {
  advanceAuthSessionEpoch();
  Storage.local.remove(AUTHENTICATION_TOKEN_KEY);
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
};

export const getAccount = createAsyncThunk<AccountDTO, number>('authentication/get_account', campusApi.account);

export const accountUpdated = createAction<{ account: AccountDTO; sessionEpoch: number }>('authentication/accountUpdated');

export const getSession = (): AppThunk<Promise<boolean>> => async dispatch => {
  if (!Storage.session.get(AUTHENTICATION_TOKEN_KEY)) {
    advanceAuthSessionEpoch();
    dispatch(sessionAbsent());
    return false;
  }
  const sessionEpoch = getAuthSessionEpoch();
  const result = await dispatch(getAccount(sessionEpoch));
  if (getAccount.fulfilled.match(result) && isAuthSessionCurrent(sessionEpoch)) {
    if (result.payload.enabled) {
      draftState.activate(result.payload.id);
      await dispatch(setLocale(result.payload.preferredLocale));
      return true;
    }
    clearAuthToken();
    draftState.clear();
    dispatch(logoutSession());
  }
  return false;
};

export const authenticate = createAsyncThunk<LoginResult, LoginRequest & { password: string }, { rejectValue: { status?: number } }>(
  'authentication/login',
  async (request, { rejectWithValue }) => {
    try {
      return await campusApi.login(request);
    } catch (error) {
      const status = axios.isAxiosError(error) ? error.response?.status : undefined;
      return rejectWithValue(status === undefined ? {} : { status });
    }
  },
);

export type LoginOutcome = 'authenticated' | 'invalidCredentials' | 'loginDenied' | 'loginUnavailable' | 'authRateLimited';
export const login =
  (email: string, password: string): AppThunk<Promise<LoginOutcome>> =>
  async dispatch => {
    const result = await dispatch(authenticate({ email, password }));
    if (authenticate.rejected.match(result)) {
      if (result.payload?.status === 401) return 'invalidCredentials';
      if (result.payload?.status === 403) return 'loginDenied';
      if (result.payload?.status === 429) return 'authRateLimited';
      return 'loginUnavailable';
    }
    clearAuthToken();
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, result.payload.token);
    const confirmed = await dispatch(getSession());
    if (!confirmed) {
      clearAuthToken();
      return 'loginUnavailable';
    }
    return 'authenticated';
  };

export const logout = (): AppThunk<Promise<boolean>> => async dispatch => {
  let revoked = true;
  try {
    if (Storage.session.get(AUTHENTICATION_TOKEN_KEY)) await campusApi.logout();
  } catch {
    revoked = false;
  } finally {
    clearAuthToken();
    draftState.clear();
    dispatch(logoutSession());
  }
  return revoked;
};

export const clearAuthentication =
  (messageKey: string): AppThunk =>
  (dispatch, getState) => {
    const accountId = getState().authentication.account.id;
    clearAuthToken();
    draftState.suspend(accountId);
    dispatch(authError(messageKey));
    dispatch(clearAuth());
  };

export const AuthenticationSlice = createSlice({
  name: 'authentication',
  initialState,
  reducers: {
    sessionAbsent: () => ({ ...initialState, sessionHasBeenFetched: true }),
    logoutSession: () => ({ ...initialState, sessionHasBeenFetched: true }),
    authError: (state, action) => ({ ...state, redirectMessage: action.payload }),
    clearAuth: state => ({ ...state, loading: false, account: {}, isAuthenticated: false, sessionHasBeenFetched: true }),
  },
  extraReducers(builder) {
    builder
      .addCase(authenticate.pending, state => {
        state.loading = true;
        state.loginError = false;
      })
      .addCase(authenticate.fulfilled, state => {
        state.loading = false;
        state.loginSuccess = true;
      })
      .addCase(authenticate.rejected, state => {
        state.loading = false;
        state.loginError = true;
      })
      .addCase(getAccount.pending, (state, action) => {
        if (action.meta.arg !== getAuthSessionEpoch()) return;
        state.loading = true;
        state.currentAccountRequestId = action.meta.requestId;
      })
      .addCase(getAccount.fulfilled, (state, action) => {
        if (action.meta.arg !== getAuthSessionEpoch() || action.meta.requestId !== state.currentAccountRequestId) return;
        state.loading = false;
        state.currentAccountRequestId = null;
        state.sessionHasBeenFetched = true;
        state.isAuthenticated = action.payload.enabled;
        state.account = action.payload;
      })
      .addCase(getAccount.rejected, (state, action) => {
        if (action.meta.arg !== getAuthSessionEpoch() || action.meta.requestId !== state.currentAccountRequestId) return;
        state.loading = false;
        state.currentAccountRequestId = null;
        state.sessionHasBeenFetched = true;
        state.isAuthenticated = false;
        state.account = {};
      })
      .addCase(accountUpdated, (state, action) => {
        if (action.payload.sessionEpoch !== getAuthSessionEpoch()) return;
        state.loading = false;
        state.currentAccountRequestId = null;
        state.account = action.payload.account;
        state.isAuthenticated = action.payload.account.enabled;
        state.sessionHasBeenFetched = true;
      });
  },
});
export const { sessionAbsent, logoutSession, authError, clearAuth } = AuthenticationSlice.actions;
export default AuthenticationSlice.reducer;
