import React from 'react';
import type { RequestState as State } from '../shared/api-client';
import { message, type MessageKey } from '../shared/locale';
import { useAppSelector } from 'app/config/store';
import type { Locale } from 'app/shared/api/campusflow';

const labels: Record<Exclude<State, 'ready'>, MessageKey> = {
  loading: 'loading',
  empty: 'empty',
  error: 'error',
  denied: 'denied',
  conflict: 'conflict',
  expired: 'expired',
  unknown: 'unknownWrite',
};

export const RequestState = ({ state, retry, emptyMessage }: { state: State; retry?: () => void; emptyMessage?: MessageKey }) => {
  const locale = useAppSelector(root => (root.locale.currentLocale || 'kk') as Locale);
  if (state === 'ready') return null;
  return (
    <div className="cf-request-state" role={state === 'loading' ? 'status' : 'alert'}>
      <p>{message(locale, state === 'empty' && emptyMessage ? emptyMessage : labels[state])}</p>
      {retry && !['loading', 'empty', 'denied', 'expired'].includes(state) && (
        <button type="button" className="cf-link-button" onClick={retry}>
          {message(locale, state === 'conflict' || state === 'unknown' ? 'reload' : 'retry')}
        </button>
      )}
    </div>
  );
};
