import { useEffect, useRef } from 'react';
import axios from 'axios';
import { getAuthSessionIdentity, isAuthSessionIdentityCurrent } from 'app/shared/reducers/auth-session';
import type { MessageKey } from '../shared/locale';

export const useAdminSession = (accountId?: number) => {
  const readGenerationRef = useRef(0);
  const lifecycleRef = useRef(0);
  const ownerRef = useRef(accountId);
  ownerRef.current = accountId;
  useEffect(
    () => () => {
      readGenerationRef.current += 1;
      lifecycleRef.current += 1;
    },
    [accountId],
  );
  const owner = () => {
    const id = ownerRef.current;
    const identity = getAuthSessionIdentity();
    return () => ownerRef.current === id && isAuthSessionIdentityCurrent(identity);
  };
  const current = () => {
    const lifecycle = lifecycleRef.current;
    const sameOwner = owner();
    return () => lifecycleRef.current === lifecycle && sameOwner();
  };
  const capture = () => {
    const readGeneration = ++readGenerationRef.current;
    const active = current();
    return () => readGenerationRef.current === readGeneration && active();
  };
  return { capture, current, owner };
};

export const adminFieldProblems = <Field extends string>(error: unknown, fields: readonly Field[]): Partial<Record<Field, MessageKey>> => {
  if (!axios.isAxiosError(error) || error.response?.status !== 400) return {};
  const data = error.response.data as { fieldErrors?: { field?: string; code?: string }[] } | undefined;
  const problems: Partial<Record<Field, MessageKey>> = {};
  for (const item of data?.fieldErrors || []) {
    if (!item.field || !fields.includes(item.field as Field)) continue;
    const field = item.field as Field;
    problems[field] =
      field === 'password'
        ? 'passwordLength'
        : item.code === 'Email'
          ? 'invalidEmail'
          : item.code === 'Size'
            ? 'adminFieldSize'
            : item.code === 'NotBlank'
              ? 'required'
              : 'adminInvalidField';
  }
  return problems;
};

export const adminProblem = (error: unknown): MessageKey | undefined => {
  if (!axios.isAxiosError(error)) return undefined;
  const code = (error.response?.data as { code?: string } | undefined)?.code;
  if (code === 'admin.lastAvailable') return 'adminLastAdmin';
  if (code === 'user.linkedStudent' || code === 'user.linkedMentor') return 'adminLinkedUser';
  return undefined;
};

export const replaceName = (template: string, name: string): string => template.replace('{name}', name);
