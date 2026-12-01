import React, { useCallback, useEffect, useRef, useState } from 'react';
import axios from 'axios';
import type {
  GlobalRole,
  InvitationBatchResult,
  InvitationDTO,
  InvitationIssuedDTO,
  InvitationStatus,
  Locale,
  PageInvitationDTO,
} from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { formatDate, localeNames, message, supportedLocales, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { invitationApi, parseEmailLines } from './invitation-api';
import { useAdminSession } from './admin-state';
import './admin.scss';

const statuses: InvitationStatus[] = ['PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED'];
const roles: GlobalRole[] = ['STUDENT', 'MENTOR', 'ADMIN', 'HEAD'];
const roleLabel = (locale: Locale, role: GlobalRole) =>
  message(
    locale,
    role === 'STUDENT' ? 'adminStudent' : role === 'MENTOR' ? 'adminMentor' : role === 'HEAD' ? 'adminHead' : 'adminAdministrator',
  );
const statusLabel = (locale: Locale, status: InvitationStatus) => message(locale, `inviteStatus${status}` as MessageKey);
const knownText = (locale: Locale, prefix: 'inviteReason_' | 'inviteProblem_', code?: string): string | undefined => {
  const key = `${prefix}${code}` as MessageKey;
  return code && message(locale, key) ? message(locale, key) : undefined;
};
const problemCode = (error: unknown): string | undefined =>
  axios.isAxiosError(error) ? (error.response?.data as { code?: string } | undefined)?.code : undefined;

export const Invitations = () => {
  const accountId = useAppSelector(s => s.authentication.account.id);
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const session = useAdminSession(accountId);
  const [filter, setFilter] = useState<InvitationStatus | ''>('');
  const [page, setPage] = useState(0);
  const [data, setData] = useState<PageInvitationDTO>();
  const [state, setState] = useState<State>('loading');
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<GlobalRole>('STUDENT');
  const [inviteLocale, setInviteLocale] = useState<Locale>(locale);
  const [bulk, setBulk] = useState('');
  const [bulkResult, setBulkResult] = useState<InvitationBatchResult>();
  const [bulkEmpty, setBulkEmpty] = useState(false);
  const [issued, setIssued] = useState<InvitationIssuedDTO>();
  const [writeState, setWriteState] = useState<State>('ready');
  const [problem, setProblem] = useState<string>();
  const [copied, setCopied] = useState(false);
  const busyRef = useRef(false);

  const load = useCallback(async () => {
    const current = session.capture();
    setState('loading');
    try {
      const result = await invitationApi.list(page, filter || undefined);
      if (!current()) return;
      setData(result);
      setState(result.content.length ? 'ready' : 'empty');
    } catch (error) {
      if (current()) setState(requestState(error));
    }
  }, [accountId, page, filter]);
  useEffect(() => {
    void load();
  }, [load]);

  const run = async (action: () => Promise<void>) => {
    if (busyRef.current) return;
    busyRef.current = true;
    const current = session.current();
    setWriteState('loading');
    setProblem(undefined);
    setCopied(false);
    try {
      await action();
      if (!current()) return;
      setWriteState('ready');
      await load();
    } catch (error) {
      if (!current()) return;
      const code = problemCode(error);
      const specific = knownText(locale, 'inviteProblem_', code);
      if (specific) {
        setProblem(specific);
        setWriteState('ready');
      } else setWriteState(requestState(error, true));
    } finally {
      busyRef.current = false;
    }
  };

  const showIssued = (value: InvitationIssuedDTO) => {
    setIssued(value);
    setBulkResult(undefined);
  };
  const createOne = (event: React.FormEvent) => {
    event.preventDefault();
    void run(async () => {
      showIssued(await invitationApi.create({ email: email.trim(), role, preferredLocale: inviteLocale }));
      setEmail('');
    });
  };
  const createMany = (event: React.FormEvent) => {
    event.preventDefault();
    const emails = parseEmailLines(bulk);
    setBulkEmpty(emails.length === 0);
    if (!emails.length) return;
    void run(async () => {
      const result = await invitationApi.createBatch(emails, role, inviteLocale);
      setBulkResult(result);
      setIssued(undefined);
      setBulk(
        result.items
          .filter(item => !item.created)
          .map(item => item.email)
          .join('\n'),
      );
    });
  };
  const resend = (invitation: InvitationDTO) =>
    void run(async () => {
      showIssued(await invitationApi.resend(invitation.id));
    });
  const revoke = (invitation: InvitationDTO) =>
    void run(async () => {
      await invitationApi.revoke(invitation.id);
    });
  const copy = async (link: string) => {
    try {
      await navigator.clipboard.writeText(link);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  };

  const linkPanel = (value: InvitationIssuedDTO, key?: string) => (
    <section className="cf-admin-editor" aria-label={message(locale, 'inviteLinkTitle')} key={key}>
      <h2>{message(locale, 'inviteLinkTitle')}</h2>
      <p>
        <strong>{value.invitation.email}</strong> · {roleLabel(locale, value.invitation.role)}
      </p>
      <input readOnly aria-label={message(locale, 'inviteLinkTitle')} value={value.inviteUrl} onFocus={event => event.target.select()} />
      <p className="cf-field-help">{message(locale, 'inviteLinkHint')}</p>
      <p role="status">{message(locale, value.emailSent ? 'inviteEmailSent' : 'inviteEmailNotSent')}</p>
      <button type="button" onClick={() => void copy(value.inviteUrl)}>
        {message(locale, 'inviteCopyLink')}
      </button>
      {copied && <span role="status"> {message(locale, 'inviteLinkCopied')}</span>}
    </section>
  );

  return (
    <section className="cf-page cf-admin">
      <header className="cf-admin-head">
        <h1>
          <CfIcon name="users" size={28} />
          {message(locale, 'invitations')}
        </h1>
      </header>

      <div className="cf-admin-editor-grid">
        <section className="cf-admin-editor" aria-label={message(locale, 'inviteSingleHeading')}>
          <h2>{message(locale, 'inviteSingleHeading')}</h2>
          <form onSubmit={createOne}>
            <div className="cf-admin-field">
              <label htmlFor="cf-invite-email">{message(locale, 'email')}</label>
              <input
                id="cf-invite-email"
                type="email"
                required
                maxLength={254}
                value={email}
                disabled={writeState === 'loading'}
                onChange={event => setEmail(event.target.value)}
              />
            </div>
            <div className="cf-admin-field">
              <label htmlFor="cf-invite-role">{message(locale, 'role')}</label>
              <select id="cf-invite-role" value={role} onChange={event => setRole(event.target.value as GlobalRole)}>
                {roles.map(item => (
                  <option key={item} value={item}>
                    {roleLabel(locale, item)}
                  </option>
                ))}
              </select>
            </div>
            <div className="cf-admin-field">
              <label htmlFor="cf-invite-locale">{message(locale, 'inviteLocale')}</label>
              <select id="cf-invite-locale" value={inviteLocale} onChange={event => setInviteLocale(event.target.value as Locale)}>
                {supportedLocales.map(item => (
                  <option key={item} value={item}>
                    {localeNames[item]}
                  </option>
                ))}
              </select>
            </div>
            <button className="cf-primary" type="submit" disabled={writeState === 'loading'}>
              {message(locale, 'inviteCreate')}
            </button>
          </form>
        </section>

        <section className="cf-admin-editor" aria-label={message(locale, 'inviteBatchHeading')}>
          <h2>{message(locale, 'inviteBatchHeading')}</h2>
          <form onSubmit={createMany} noValidate>
            <div className="cf-admin-field">
              <label htmlFor="cf-invite-bulk">{message(locale, 'inviteBatchEmails')}</label>
              <textarea
                id="cf-invite-bulk"
                rows={6}
                value={bulk}
                aria-describedby="cf-invite-bulk-help"
                disabled={writeState === 'loading'}
                onChange={event => {
                  setBulk(event.target.value);
                  setBulkEmpty(false);
                }}
              />
              <small id="cf-invite-bulk-help">{message(locale, 'inviteBatchHelp')}</small>
              {bulkEmpty && <small role="alert">{message(locale, 'inviteInvalidList')}</small>}
            </div>
            <button className="cf-primary" type="submit" disabled={writeState === 'loading'}>
              {message(locale, 'inviteBatchCreate')}
            </button>
          </form>
        </section>
      </div>

      {problem && <p role="alert">{problem}</p>}
      {!problem && writeState !== 'ready' && <RequestState state={writeState} />}
      {issued && linkPanel(issued)}
      {bulkResult && (
        <section className="cf-admin-editor" aria-label={message(locale, 'inviteBatchHeading')}>
          <p role="status">
            {message(locale, 'inviteBatchSummary')
              .replace('{created}', String(bulkResult.created))
              .replace('{rejected}', String(bulkResult.rejected))}
          </p>
          <ul>
            {bulkResult.items.map((item, index) =>
              item.issued ? (
                <li key={`${item.email}-${index}`}>{linkPanel(item.issued, item.email)}</li>
              ) : (
                <li key={`${item.email}-${index}`}>
                  {item.email}: {knownText(locale, 'inviteReason_', item.reason) || item.reason}
                </li>
              ),
            )}
          </ul>
        </section>
      )}

      <div className="cf-admin-filters">
        <label>
          {message(locale, 'inviteStatus')}
          <select
            value={filter}
            onChange={event => {
              setFilter(event.target.value as InvitationStatus | '');
              setPage(0);
            }}
          >
            <option value="">{message(locale, 'inviteAllStatuses')}</option>
            {statuses.map(item => (
              <option key={item} value={item}>
                {statusLabel(locale, item)}
              </option>
            ))}
          </select>
        </label>
      </div>
      <RequestState state={state} retry={load} emptyMessage="inviteEmpty" />
      {state === 'ready' && data && (
        <div className="cf-admin-table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">{message(locale, 'email')}</th>
                <th scope="col">{message(locale, 'role')}</th>
                <th scope="col">{message(locale, 'inviteStatus')}</th>
                <th scope="col">{message(locale, 'inviteExpires')}</th>
                <th scope="col">{message(locale, 'inviteActions')}</th>
              </tr>
            </thead>
            <tbody>
              {data.content.map(invitation => (
                <tr key={invitation.id}>
                  <td>{invitation.email}</td>
                  <td>{roleLabel(locale, invitation.role)}</td>
                  <td>{statusLabel(locale, invitation.status)}</td>
                  <td>{formatDate(invitation.expiresAt, locale)}</td>
                  <td>
                    {(invitation.status === 'PENDING' || invitation.status === 'EXPIRED') && (
                      <button type="button" disabled={writeState === 'loading'} onClick={() => resend(invitation)}>
                        {message(locale, 'inviteResend')}
                      </button>
                    )}
                    {invitation.status === 'PENDING' && (
                      <button type="button" disabled={writeState === 'loading'} onClick={() => revoke(invitation)}>
                        {message(locale, 'inviteRevoke')}
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && data.totalPages > 1 && (
        <nav className="cf-admin-pages" aria-label={message(locale, 'pages')}>
          <button type="button" disabled={page === 0} onClick={() => setPage(n => n - 1)}>
            {message(locale, 'previous')}
          </button>
          <span>
            {message(locale, 'page')} {page + 1} {message(locale, 'of')} {data.totalPages}
          </span>
          <button type="button" disabled={page + 1 >= data.totalPages} onClick={() => setPage(n => n + 1)}>
            {message(locale, 'next')}
          </button>
        </nav>
      )}
    </section>
  );
};
export default Invitations;
