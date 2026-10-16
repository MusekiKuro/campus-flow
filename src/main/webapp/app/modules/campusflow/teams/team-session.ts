import { useEffect, useRef } from 'react';
import { getAuthSessionIdentity, isAuthSessionIdentityCurrent } from 'app/shared/reducers/auth-session';

export const useTeamSession = (accountId?: number, resourceId?: number) => {
  const readGenerationRef = useRef(0);
  const lifecycleRef = useRef(0);
  const ownerRef = useRef(accountId);
  const resourceRef = useRef(resourceId);
  ownerRef.current = accountId;
  resourceRef.current = resourceId;
  useEffect(
    () => () => {
      readGenerationRef.current += 1;
      lifecycleRef.current += 1;
    },
    [accountId, resourceId],
  );
  const capture = () => {
    const sequence = ++readGenerationRef.current;
    const lifecycle = lifecycleRef.current;
    const identity = getAuthSessionIdentity();
    const id = ownerRef.current;
    const resource = resourceRef.current;
    return () =>
      sequence === readGenerationRef.current &&
      lifecycle === lifecycleRef.current &&
      id === ownerRef.current &&
      resource === resourceRef.current &&
      isAuthSessionIdentityCurrent(identity);
  };
  const current = () => {
    const identity = getAuthSessionIdentity();
    const lifecycle = lifecycleRef.current;
    const id = ownerRef.current;
    const resource = resourceRef.current;
    return () =>
      lifecycle === lifecycleRef.current &&
      id === ownerRef.current &&
      resource === resourceRef.current &&
      isAuthSessionIdentityCurrent(identity);
  };
  const invalidateReads = () => {
    readGenerationRef.current += 1;
  };
  return { capture, current, invalidateReads };
};
