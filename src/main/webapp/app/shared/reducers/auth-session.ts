import { Storage } from 'react-jhipster';

import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';

export type AuthSessionIdentity = Readonly<{
  epoch: number;
  token: string | undefined;
}>;

let authSessionEpoch = 0;

export const getAuthSessionEpoch = (): number => authSessionEpoch;

export const advanceAuthSessionEpoch = (): number => ++authSessionEpoch;

export const getAuthSessionIdentity = (): AuthSessionIdentity => ({
  epoch: authSessionEpoch,
  token: Storage.session.get(AUTHENTICATION_TOKEN_KEY),
});

export const isAuthSessionIdentityCurrent = (identity: AuthSessionIdentity): boolean => {
  const current = getAuthSessionIdentity();
  return identity.epoch === current.epoch && identity.token === current.token;
};

export const isAuthSessionCurrent = (sessionEpoch: number): boolean =>
  sessionEpoch === authSessionEpoch && Boolean(Storage.session.get(AUTHENTICATION_TOKEN_KEY));
