import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import type { Locale, NotificationDTO, PageNotificationDTO } from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { getAuthSessionIdentity, isAuthSessionIdentityCurrent } from 'app/shared/reducers/auth-session';
import { campusApi, requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatDate, formatNumber, message } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import './notifications.scss';

const positiveId = (value: number): boolean => Number.isSafeInteger(value) && value > 0;

export const notificationTargetPath = (item: NotificationDTO): string | undefined => {
  if (!positiveId(item.targetId) || item.type === 'MENTOR_ASSIGNMENT_ENDED') return undefined;
  if (item.type === 'DEADLINE_APPROACHING') {
    if (item.targetType === 'PROJECT') return `/projects/${item.targetId}/overview`;
    if (item.targetType === 'TASK') return `/tasks/${item.targetId}`;
    if (item.targetType === 'MILESTONE') return `/milestones/${item.targetId}`;
    return undefined;
  }
  if (
    item.targetType === 'PROJECT' &&
    [
      'MENTOR_ASSIGNED',
      'PROJECT_APPROVED',
      'PROJECT_REJECTED',
      'NEW_FEEDBACK',
      'EVALUATION_RECEIVED',
      'CONSULTATION_BOOKED',
      'CONSULTATION_CANCELLED',
    ].includes(item.type)
  ) {
    return `/projects/${item.targetId}/overview`;
  }
  if (item.targetType === 'TASK' && item.type === 'TASK_ASSIGNED') return `/tasks/${item.targetId}`;
  if (item.targetType === 'MEMBERSHIP_REQUEST' && ['JOIN_REQUEST', 'INVITATION', 'MEMBERSHIP_DECIDED'].includes(item.type)) {
    return `/notifications/membership-request/${item.targetId}`;
  }
  return undefined;
};

type RowFeedback = { id: number; ownerKey: string; state: 'conflict' | 'unknown' | 'readFailed' };
type UnresolvedReadIds = { ownerKey: string; ids: Set<number> };

export const Notifications = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const accountId = useAppSelector(state => state.authentication.account.id);
  const authenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const authIdentity = getAuthSessionIdentity();
  const ownerKey = `${accountId ?? 0}:${authIdentity.epoch}`;
  const [page, setPage] = useState(0);
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [data, setData] = useState<PageNotificationDTO>();
  const [loadedKey, setLoadedKey] = useState('');
  const [status, setStatus] = useState<State>('loading');
  const [rowFeedback, setRowFeedback] = useState<RowFeedback>();
  const [unresolvedReadIds, setUnresolvedReadIds] = useState<UnresolvedReadIds>(() => ({ ownerKey, ids: new Set() }));
  const [busyReadId, setBusyReadId] = useState<number>();
  const requestIdentityRef = useRef(0);
  const activeReadRef = useRef<AbortController | undefined>(undefined);
  const activeReconcileRef = useRef<AbortController | undefined>(undefined);
  const activeWriteRef = useRef<AbortController | undefined>(undefined);
  const busyReadRef = useRef<number | undefined>(undefined);
  const currentPageRef = useRef(page);
  const currentFilterRef = useRef(unreadOnly);
  const currentOwnerKeyRef = useRef(ownerKey);
  const accountIdRef = useRef(accountId);
  const authenticatedRef = useRef(authenticated);
  currentPageRef.current = page;
  currentFilterRef.current = unreadOnly;
  currentOwnerKeyRef.current = ownerKey;
  accountIdRef.current = accountId;
  authenticatedRef.current = authenticated;

  const pageKey = `${ownerKey}:${page}:${unreadOnly ? 'unread' : 'all'}`;
  const visibleData = loadedKey === pageKey ? data : undefined;
  const visibleStatus: State = loadedKey === pageKey ? status : 'loading';
  const visibleFeedback = rowFeedback?.ownerKey === ownerKey ? rowFeedback : undefined;
  const currentUnresolvedReadIds = unresolvedReadIds.ownerKey === ownerKey ? unresolvedReadIds.ids : new Set<number>();

  const addUnresolvedReadId = (id: number, requestOwner: string) => {
    setUnresolvedReadIds(current => {
      const ids = new Set(current.ownerKey === requestOwner ? current.ids : []);
      ids.add(id);
      return { ownerKey: requestOwner, ids };
    });
  };
  const clearUnresolvedReadId = (id: number, requestOwner: string) => {
    setUnresolvedReadIds(current => {
      if (current.ownerKey !== requestOwner || !current.ids.has(id)) return current;
      const ids = new Set(current.ids);
      ids.delete(id);
      return { ownerKey: requestOwner, ids };
    });
  };

  const load = useCallback(
    async (requestedPage = currentPageRef.current, requestedUnreadOnly = currentFilterRef.current) => {
      activeReadRef.current?.abort();
      const controller = new AbortController();
      activeReadRef.current = controller;
      const requestId = ++requestIdentityRef.current;
      const requestOwner = ownerKey;
      const sessionIdentity = getAuthSessionIdentity();
      const key = `${requestOwner}:${requestedPage}:${requestedUnreadOnly ? 'unread' : 'all'}`;
      const isCurrent = () =>
        requestId === requestIdentityRef.current &&
        requestOwner === currentOwnerKeyRef.current &&
        requestedPage === currentPageRef.current &&
        requestedUnreadOnly === currentFilterRef.current &&
        authenticatedRef.current &&
        positiveId(accountIdRef.current ?? 0) &&
        isAuthSessionIdentityCurrent(sessionIdentity) &&
        !controller.signal.aborted;
      setLoadedKey(key);
      setStatus('loading');
      if (!authenticated || !positiveId(accountId ?? 0)) {
        setData(undefined);
        setStatus('denied');
        return undefined;
      }
      try {
        const result = await campusApi.notifications(requestedPage, { unreadOnly: requestedUnreadOnly, signal: controller.signal });
        if (!isCurrent()) return undefined;
        setData(result);
        setStatus(result.content.length ? 'ready' : 'empty');
        return result;
      } catch (error) {
        if (!isCurrent()) return undefined;
        setData(undefined);
        setStatus(requestState(error));
        return undefined;
      }
    },
    [accountId, authenticated, ownerKey],
  );

  useEffect(() => {
    void load(page, unreadOnly);
    return () => {
      requestIdentityRef.current += 1;
      activeReadRef.current?.abort();
    };
  }, [load, locale, page, unreadOnly]);

  useEffect(() => {
    setRowFeedback(undefined);
    setUnresolvedReadIds({ ownerKey, ids: new Set() });
    setBusyReadId(undefined);
    busyReadRef.current = undefined;
    activeWriteRef.current?.abort();
    return () => {
      activeWriteRef.current?.abort();
      activeReconcileRef.current?.abort();
    };
  }, [ownerKey]);

  const refreshWriteState = async (id: number, writeError?: unknown) => {
    const requestOwner = ownerKey;
    const sessionIdentity = getAuthSessionIdentity();
    activeReconcileRef.current?.abort();
    const controller = new AbortController();
    activeReconcileRef.current = controller;
    const isCurrent = () =>
      activeReconcileRef.current === controller &&
      requestOwner === currentOwnerKeyRef.current &&
      authenticatedRef.current &&
      positiveId(accountIdRef.current ?? 0) &&
      isAuthSessionIdentityCurrent(sessionIdentity) &&
      !controller.signal.aborted;
    addUnresolvedReadId(id, requestOwner);
    const setUnknown = () => {
      if (isCurrent()) setRowFeedback({ id, ownerKey: requestOwner, state: 'unknown' });
    };

    try {
      let requestedPage = 0;
      let totalPages = 1;
      let current: NotificationDTO | undefined;
      while (requestedPage < totalPages) {
        const result = await campusApi.notifications(requestedPage, { unreadOnly: false, signal: controller.signal });
        if (!isCurrent()) return;
        current = result.content.find(notification => notification.id === id);
        if (current) break;
        totalPages = Math.max(0, result.totalPages);
        requestedPage += 1;
      }

      if (!isCurrent()) return;
      if (!current) {
        setUnknown();
        return;
      }
      if (current.readAt) {
        await load(currentPageRef.current, currentFilterRef.current);
        if (isCurrent()) {
          clearUnresolvedReadId(id, requestOwner);
          setRowFeedback(undefined);
        }
        return;
      }
      clearUnresolvedReadId(id, requestOwner);
      const writeState = writeError === undefined ? 'error' : requestState(writeError, true);
      setRowFeedback({ id, ownerKey: requestOwner, state: writeState === 'conflict' ? 'conflict' : 'readFailed' });
    } catch {
      setUnknown();
    } finally {
      if (activeReconcileRef.current === controller) activeReconcileRef.current = undefined;
    }
  };

  const retry = () => {
    if (visibleFeedback?.state === 'unknown') void refreshWriteState(visibleFeedback.id);
    else void load();
  };

  const mark = async (item: NotificationDTO) => {
    if (
      busyReadRef.current !== undefined ||
      (unresolvedReadIds.ownerKey === ownerKey && unresolvedReadIds.ids.has(item.id)) ||
      !authenticated ||
      !positiveId(accountId ?? 0)
    )
      return;
    const requestOwner = ownerKey;
    const sessionIdentity = getAuthSessionIdentity();
    const controller = new AbortController();
    activeWriteRef.current?.abort();
    activeWriteRef.current = controller;
    busyReadRef.current = item.id;
    setBusyReadId(item.id);
    setRowFeedback(undefined);
    const isCurrent = () =>
      requestOwner === currentOwnerKeyRef.current &&
      authenticatedRef.current &&
      positiveId(accountIdRef.current ?? 0) &&
      isAuthSessionIdentityCurrent(sessionIdentity) &&
      !controller.signal.aborted;
    try {
      await campusApi.markRead(item.id, item.version, controller.signal);
      if (isCurrent()) await load(currentPageRef.current, currentFilterRef.current);
    } catch (error) {
      if (isCurrent()) void refreshWriteState(item.id, error);
    } finally {
      if (requestOwner === currentOwnerKeyRef.current) {
        busyReadRef.current = undefined;
        setBusyReadId(undefined);
      }
    }
  };

  const changeFilter = (value: string) => {
    setRowFeedback(undefined);
    setPage(0);
    setUnreadOnly(value === 'unread');
  };
  const emptyMessage =
    visibleData?.totalElements === 0 ? (unreadOnly ? 'notificationNoUnread' : 'notificationEmpty') : 'notificationNoResults';

  return (
    <section className="cf-page cf-notification-page">
      <h1>
        <CfIcon name="bell" size={28} />
        {message(locale, 'notifications')}
      </h1>
      <div className="cf-notification-filter">
        <label htmlFor="cf-notification-filter">{message(locale, 'notificationFilter')}</label>
        <select id="cf-notification-filter" value={unreadOnly ? 'unread' : 'all'} onChange={event => changeFilter(event.target.value)}>
          <option value="all">{message(locale, 'notificationAll')}</option>
          <option value="unread">{message(locale, 'notificationUnread')}</option>
        </select>
      </div>
      <RequestState state={visibleStatus} retry={retry} emptyMessage={emptyMessage} />
      {visibleData && visibleStatus !== 'loading' && (
        <>
          <ul className="cf-notifications">
            {visibleData.content.map(item => {
              const target = notificationTargetPath(item);
              const feedback = currentUnresolvedReadIds.has(item.id)
                ? 'unknown'
                : visibleFeedback?.id === item.id
                  ? visibleFeedback.state
                  : undefined;
              return (
                <li key={item.id}>
                  <div className="cf-notification-content">
                    <h2>{item.title}</h2>
                    <p className="cf-notification-status">
                      {message(locale, item.readAt ? 'notificationReadState' : 'notificationUnreadState')}
                    </p>
                    <p>{item.body}</p>
                    <time dateTime={item.createdAt}>{formatDate(item.createdAt, locale)}</time>
                  </div>
                  <div className="cf-notification-actions">
                    {!item.readAt && (
                      <button
                        type="button"
                        className="cf-link-button"
                        onClick={() => void mark(item)}
                        disabled={busyReadId !== undefined || feedback === 'unknown'}
                      >
                        {message(locale, busyReadId === item.id ? 'saveBusy' : 'notificationRead')}
                      </button>
                    )}
                    {target && (
                      <Link to={target}>
                        {message(locale, item.targetType === 'MEMBERSHIP_REQUEST' ? 'notificationViewRequest' : 'open')}
                      </Link>
                    )}
                    {feedback === 'conflict' && <RequestState state="conflict" retry={() => void refreshWriteState(item.id)} />}
                    {feedback === 'unknown' && <RequestState state="unknown" retry={() => void refreshWriteState(item.id)} />}
                    {feedback === 'readFailed' && <p role="alert">{message(locale, 'notificationReadFailed')}</p>}
                  </div>
                </li>
              );
            })}
          </ul>
          {visibleData.totalPages > 1 && (
            <nav className="cf-pagination" aria-label={message(locale, 'notifications')}>
              <button type="button" onClick={() => setPage(Math.max(0, page - 1))} disabled={page === 0}>
                {message(locale, 'previous')}
              </button>
              <span>
                {message(locale, 'page')} {formatNumber(page + 1, locale)} {message(locale, 'of')}{' '}
                {formatNumber(visibleData.totalPages, locale)}
              </span>
              <button type="button" onClick={() => setPage(page + 1)} disabled={page + 1 >= visibleData.totalPages}>
                {message(locale, 'next')}
              </button>
            </nav>
          )}
        </>
      )}
    </section>
  );
};

export default Notifications;
