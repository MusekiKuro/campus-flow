import React, { useCallback, useEffect, useRef, useState } from 'react';
import type {
  AdminUserCreateRequestWritable,
  AdminUserDTO,
  AdminUserUpdateRequest,
  GlobalRole,
  Locale,
  PageAdminUserDTO,
} from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { draftState } from '../shared/draft-state';
import { requestState, validPassword, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { localeNames, message, supportedLocales, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { adminApi, type UserFilters } from './admin-api';
import { adminFieldProblems, adminProblem, replaceName, useAdminSession } from './admin-state';
import './admin.scss';

type UserForm = AdminUserCreateRequestWritable & { enabled: boolean; expectedVersion?: number };
type UserField = 'firstName' | 'lastName' | 'email' | 'password' | 'role' | 'preferredLocale' | 'enabled';
const userFields: UserField[] = ['firstName', 'lastName', 'email', 'password', 'role', 'preferredLocale', 'enabled'];
const safeDraft = (form: UserForm) => ({
  firstName: form.firstName,
  lastName: form.lastName,
  email: form.email,
  role: form.role,
  preferredLocale: form.preferredLocale,
  enabled: form.enabled,
  expectedVersion: form.expectedVersion,
});
const userIdentity = (email: string) => email.trim().toLocaleLowerCase();
const blank = (locale: Locale): UserForm => ({
  firstName: '',
  lastName: '',
  email: '',
  password: '',
  role: 'STUDENT',
  preferredLocale: locale,
  enabled: true,
});
const fromUser = (user: AdminUserDTO): UserForm => ({
  firstName: user.firstName,
  lastName: user.lastName,
  email: user.email,
  password: '',
  role: user.role,
  preferredLocale: user.preferredLocale,
  enabled: user.enabled,
  expectedVersion: user.version,
});
const sameUser = (user: AdminUserDTO, form: UserForm) =>
  user.firstName === form.firstName.trim() &&
  user.lastName === form.lastName.trim() &&
  user.email === form.email.trim() &&
  user.role === form.role &&
  user.preferredLocale === form.preferredLocale &&
  user.enabled === form.enabled;
const roleLabel = (locale: Locale, role: GlobalRole) =>
  message(
    locale,
    role === 'STUDENT' ? 'adminStudent' : role === 'MENTOR' ? 'adminMentor' : role === 'HEAD' ? 'adminHead' : 'adminAdministrator',
  );

// The editor and table intentionally share one account-bound operation lifecycle.
// eslint-disable-next-line complexity
export const Users = () => {
  const accountId = useAppSelector(s => s.authentication.account.id);
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const session = useAdminSession(accountId);
  const [filters, setFilters] = useState<UserFilters>({});
  const [page, setPage] = useState(0);
  const [data, setData] = useState<PageAdminUserDTO>();
  const [state, setState] = useState<State>('loading');
  const [loadedOwner, setLoadedOwner] = useState<number>();
  const [mode, setMode] = useState<'create' | 'edit' | null>(null);
  const [target, setTarget] = useState<AdminUserDTO>();
  const [form, setForm] = useState<UserForm>(() => blank(locale));
  const [formOwner, setFormOwner] = useState(accountId);
  const [writeState, setWriteState] = useState<State>('ready');
  const [specific, setSpecific] = useState<ReturnType<typeof adminProblem>>();
  const [currentUser, setCurrentUser] = useState<AdminUserDTO>();
  const [unknownCreate, setUnknownCreate] = useState(false);
  const [unknownIdentities, setUnknownIdentities] = useState<string[]>([]);
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<UserField, MessageKey>>>({});
  const [notice, setNotice] = useState('');
  const busyRef = useRef(false);
  const editorRef = useRef<{ key: string | null; generation: number }>({ key: null, generation: 0 });
  const visibleState = loadedOwner === accountId ? state : 'loading';
  const visibleForm = formOwner === accountId ? form : blank(locale);
  const visibleMode = formOwner === accountId ? mode : null;

  useEffect(() => {
    editorRef.current = { key: null, generation: editorRef.current.generation + 1 };
    setFormOwner(accountId);
    setMode(null);
    setTarget(undefined);
    setCurrentUser(undefined);
    setUnknownCreate(false);
    setUnknownIdentities(
      accountId ? (draftState.get(accountId, 'admin-user-uncertain', 'new')?.identities as string[] | undefined) || [] : [],
    );
    setFieldErrors({});
    setForm(blank(locale));
    setWriteState('ready');
    setNotice('');
  }, [accountId]);

  const startEditor = (key: string) => {
    editorRef.current = { key, generation: editorRef.current.generation + 1 };
  };
  const operationCurrent = () => {
    const generation = editorRef.current.generation;
    const active = session.current();
    return () => active() && editorRef.current.generation === generation;
  };
  const editorCurrent = (key: string) => {
    const active = operationCurrent();
    return () => active() && editorRef.current.key === key;
  };
  const rememberUnknown = (identity: string) => {
    const previous = accountId ? (draftState.get(accountId, 'admin-user-uncertain', 'new')?.identities as string[] | undefined) || [] : [];
    const identities = [...new Set([...previous, identity])];
    setUnknownIdentities(identities);
    if (accountId) draftState.set(accountId, 'admin-user-uncertain', 'new', { identities });
  };
  const forgetUnknown = (identity: string, updateUi: boolean) => {
    const previous = accountId ? (draftState.get(accountId, 'admin-user-uncertain', 'new')?.identities as string[] | undefined) || [] : [];
    const identities = previous.filter(value => value !== identity);
    if (updateUi) setUnknownIdentities(identities);
    if (accountId) {
      if (identities.length) draftState.set(accountId, 'admin-user-uncertain', 'new', { identities });
      else draftState.delete(accountId, 'admin-user-uncertain', 'new');
    }
  };

  const load = useCallback(async () => {
    const current = session.capture();
    setState('loading');
    try {
      const result = await adminApi.users(page, filters);
      if (!current()) return;
      setData(result);
      setLoadedOwner(accountId);
      setState(result.content.length ? 'ready' : 'empty');
    } catch (error) {
      if (current()) {
        setLoadedOwner(accountId);
        setState(requestState(error));
      }
    }
  }, [accountId, page, filters.role, filters.enabled]);
  useEffect(() => {
    void load();
  }, [load]);

  const change = <K extends keyof UserForm>(key: K, value: UserForm[K]) => {
    const next = { ...visibleForm, [key]: value };
    setForm(next);
    setFormOwner(accountId);
    if (!unknownCreate && writeState !== 'conflict' && writeState !== 'unknown') setWriteState('ready');
    setFieldErrors(previous => ({ ...previous, [key]: undefined }));
    setSpecific(undefined);
    setNotice('');
    if (accountId) draftState.set(accountId, 'admin-user', visibleMode === 'edit' ? String(target?.id) : 'new', safeDraft(next));
  };
  const openCreate = () => {
    startEditor('create');
    const cached = accountId && (draftState.get(accountId, 'admin-user', 'new') as Partial<UserForm> | undefined);
    const uncertain = accountId && (draftState.get(accountId, 'admin-user-uncertain', 'new')?.identities as string[] | undefined);
    setUnknownIdentities(uncertain || []);
    setForm({ ...blank(locale), ...cached, password: '' });
    if (accountId && cached) draftState.set(accountId, 'admin-user', 'new', safeDraft({ ...blank(locale), ...cached, password: '' }));
    setFormOwner(accountId);
    setMode('create');
    setTarget(undefined);
    setCurrentUser(undefined);
    setWriteState(uncertain?.length ? 'unknown' : 'ready');
    setSpecific(undefined);
    setUnknownCreate(Boolean(uncertain?.length));
    setFieldErrors({});
    setNotice('');
  };
  const openEdit = (user: AdminUserDTO) => {
    startEditor(`edit:${user.id}`);
    const cached = accountId && (draftState.get(accountId, 'admin-user', String(user.id)) as Partial<UserForm> | undefined);
    const stale = Boolean(cached && cached.expectedVersion !== user.version);
    setForm(cached ? { ...fromUser(user), ...cached, password: '' } : fromUser(user));
    if (accountId && cached)
      draftState.set(accountId, 'admin-user', String(user.id), safeDraft({ ...fromUser(user), ...cached, password: '' }));
    setFormOwner(accountId);
    setMode('edit');
    setTarget(user);
    setCurrentUser(stale ? user : undefined);
    setWriteState(stale ? 'conflict' : 'ready');
    setSpecific(undefined);
    setUnknownCreate(false);
    setFieldErrors({});
    setNotice('');
  };
  const close = () => {
    editorRef.current = { key: null, generation: editorRef.current.generation + 1 };
    setMode(null);
    setTarget(undefined);
    setCurrentUser(undefined);
    setUnknownCreate(false);
    setForm(current => ({ ...current, password: '' }));
    setFieldErrors({});
    setWriteState('ready');
    setSpecific(undefined);
  };
  const startDifferent = () => {
    startEditor('create');
    setForm(blank(locale));
    setFormOwner(accountId);
    setUnknownCreate(false);
    setWriteState('ready');
    setFieldErrors({});
    if (accountId) draftState.delete(accountId, 'admin-user', 'new');
  };
  const reconcile = async () => {
    if (visibleMode === 'create') {
      await load();
      return;
    }
    if (!target) return;
    const current = editorCurrent(`edit:${target.id}`);
    setWriteState('loading');
    try {
      const latest = await adminApi.user(target.id);
      if (!current()) return;
      setCurrentUser(latest);
      if (sameUser(latest, visibleForm)) {
        setForm(fromUser(latest));
        setTarget(latest);
        setWriteState('ready');
        setNotice(message(locale, 'adminUserSaved'));
        if (accountId) draftState.delete(accountId, 'admin-user', String(target.id));
      } else setWriteState('conflict');
    } catch (error) {
      if (current()) setWriteState(requestState(error));
    }
  };
  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busyRef.current || unknownCreate || !visibleMode || writeState === 'conflict' || writeState === 'unknown') return;
    const payload = {
      ...visibleForm,
      firstName: visibleForm.firstName.trim(),
      lastName: visibleForm.lastName.trim(),
      email: visibleForm.email.trim(),
    };
    if (!payload.firstName || !payload.lastName || !payload.email || (visibleMode === 'create' && !validPassword(payload.password))) {
      setWriteState('error');
      return;
    }
    if (visibleMode === 'create' && unknownIdentities.includes(userIdentity(payload.email))) {
      setUnknownCreate(true);
      setWriteState('unknown');
      return;
    }
    busyRef.current = true;
    setWriteState('loading');
    setSpecific(undefined);
    setNotice('');
    const identity = userIdentity(payload.email);
    if (visibleMode === 'create') rememberUnknown(identity);
    const current = editorCurrent(visibleMode === 'create' ? 'create' : `edit:${target?.id}`);
    const owner = session.owner();
    try {
      if (visibleMode === 'create') {
        await adminApi.createUser({
          firstName: payload.firstName,
          lastName: payload.lastName,
          email: payload.email,
          password: payload.password,
          role: payload.role,
          preferredLocale: payload.preferredLocale,
        });
        const active = current();
        if (owner()) forgetUnknown(identity, active);
        if (!active) return;
        if (accountId) draftState.delete(accountId, 'admin-user', 'new');
      } else if (target) {
        const updateRequest: AdminUserUpdateRequest = {
          firstName: payload.firstName,
          lastName: payload.lastName,
          email: payload.email,
          role: payload.role,
          preferredLocale: payload.preferredLocale,
          enabled: payload.enabled,
          expectedVersion: target.version,
        };
        await adminApi.updateUser(target.id, updateRequest);
        if (!current()) return;
        if (accountId) draftState.delete(accountId, 'admin-user', String(target.id));
      }
      close();
      setNotice(message(locale, 'adminUserSaved'));
      await load();
    } catch (error) {
      const next = requestState(error, true);
      const active = current();
      if (visibleMode === 'create' && next !== 'unknown' && owner()) forgetUnknown(identity, active);
      if (!active) return;
      const problems = adminFieldProblems(error, userFields);
      if (Object.keys(problems).length) {
        setFieldErrors(problems);
        setWriteState('ready');
        setForm(previous => ({ ...previous, password: '' }));
        return;
      }
      setSpecific(adminProblem(error));
      if (visibleMode === 'create' && next === 'unknown') {
        setUnknownCreate(true);
        setForm(previous => ({ ...previous, password: '' }));
      }
      setWriteState(next);
      if (next === 'unknown' && visibleMode === 'edit') void reconcile();
    } finally {
      busyRef.current = false;
    }
  };
  const remove = async (user: AdminUserDTO) => {
    if (busyRef.current || !window.confirm(message(locale, 'adminConfirmDeleteUser'))) return;
    busyRef.current = true;
    setWriteState('loading');
    setSpecific(undefined);
    setNotice('');
    const current = operationCurrent();
    try {
      await adminApi.deleteUser(user.id, user.version);
      if (current()) {
        close();
        await load();
      }
    } catch (error) {
      if (current()) {
        setSpecific(adminProblem(error));
        setWriteState(requestState(error, true));
        if (requestState(error, true) === 'unknown') void load();
      }
    } finally {
      busyRef.current = false;
    }
  };
  const updateFilter = (next: UserFilters) => {
    setPage(0);
    setFilters(next);
  };
  return (
    <section className="cf-page cf-admin">
      <header className="cf-admin-head">
        <h1>
          <CfIcon name="users" size={28} />
          {message(locale, 'adminUsersTitle')}
        </h1>
        <button className="cf-primary" type="button" onClick={openCreate}>
          {message(locale, 'adminCreateUser')}
        </button>
      </header>
      <div className="cf-admin-filters">
        <label>
          {message(locale, 'adminRoleFilter')}
          <select
            value={filters.role || ''}
            onChange={e => updateFilter({ ...filters, role: e.target.value ? (e.target.value as GlobalRole) : undefined })}
          >
            <option value="">{message(locale, 'adminAllRoles')}</option>
            {(['STUDENT', 'MENTOR', 'ADMIN', 'HEAD'] as const).map(role => (
              <option key={role} value={role}>
                {roleLabel(locale, role)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {message(locale, 'adminStatusFilter')}
          <select
            value={filters.enabled === undefined ? '' : String(filters.enabled)}
            onChange={e => updateFilter({ ...filters, enabled: e.target.value === '' ? undefined : e.target.value === 'true' })}
          >
            <option value="">{message(locale, 'adminAllStatuses')}</option>
            <option value="true">{message(locale, 'adminEnabled')}</option>
            <option value="false">{message(locale, 'adminBlocked')}</option>
          </select>
        </label>
      </div>
      <RequestState state={visibleState} retry={load} emptyMessage="adminUserEmpty" />
      {!visibleMode && specific && <p role="alert">{message(locale, specific)}</p>}
      {!visibleMode && !specific && writeState !== 'ready' && (
        <RequestState
          state={writeState}
          retry={writeState === 'error' || writeState === 'conflict' || writeState === 'unknown' ? load : undefined}
        />
      )}
      {notice && <p role="status">{notice}</p>}
      {visibleState === 'ready' && data && (
        <div className="cf-admin-table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">{message(locale, 'adminUserName')}</th>
                <th scope="col">{message(locale, 'email')}</th>
                <th scope="col">{message(locale, 'role')}</th>
                <th scope="col">{message(locale, 'adminStatus')}</th>
                <th scope="col">{message(locale, 'adminActions')}</th>
              </tr>
            </thead>
            <tbody>
              {data.content.map(user => (
                <tr key={user.id}>
                  <td>
                    {user.firstName} {user.lastName}
                  </td>
                  <td>{user.email}</td>
                  <td>
                    <span className="cf-admin-cell-label" aria-hidden="true">
                      {message(locale, 'role')}:{' '}
                    </span>
                    {roleLabel(locale, user.role)}
                  </td>
                  <td>
                    <span className="cf-admin-cell-label" aria-hidden="true">
                      {message(locale, 'adminStatus')}:{' '}
                    </span>
                    {message(locale, user.enabled ? 'adminEnabled' : 'adminBlocked')}
                  </td>
                  <td>
                    <button type="button" onClick={() => openEdit(user)}>
                      {replaceName(message(locale, 'adminEditUser'), `${user.firstName} ${user.lastName}`)}
                    </button>
                    <button
                      type="button"
                      aria-label={replaceName(message(locale, 'adminDeleteUserNamed'), `${user.firstName} ${user.lastName}`)}
                      onClick={() => void remove(user)}
                    >
                      {message(locale, 'adminDeleteUser')}
                    </button>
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
      {visibleMode && (
        <section className="cf-admin-editor" aria-label={message(locale, visibleMode === 'create' ? 'adminCreateUser' : 'adminSaveUser')}>
          <h2>{message(locale, visibleMode === 'create' ? 'adminCreateUser' : 'adminSaveUser')}</h2>
          <form onSubmit={submit}>
            {(['firstName', 'lastName', 'email'] as const).map(field => (
              <div className="cf-admin-field" key={field}>
                <label htmlFor={`cf-admin-user-${field}`}>{message(locale, field)}</label>
                <input
                  id={`cf-admin-user-${field}`}
                  required
                  type={field === 'email' ? 'email' : 'text'}
                  maxLength={field === 'email' ? 254 : 200}
                  value={visibleForm[field]}
                  aria-invalid={Boolean(fieldErrors[field])}
                  aria-describedby={fieldErrors[field] ? `cf-admin-user-${field}-error` : undefined}
                  disabled={writeState === 'loading'}
                  onChange={e => change(field, e.target.value)}
                />
                {fieldErrors[field] && (
                  <small id={`cf-admin-user-${field}-error`} role="alert">
                    {message(locale, fieldErrors[field])}
                  </small>
                )}
              </div>
            ))}
            {visibleMode === 'create' && (
              <div className="cf-admin-field">
                <label htmlFor="cf-admin-user-password">{message(locale, 'password')}</label>
                <input
                  id="cf-admin-user-password"
                  required
                  type="password"
                  minLength={4}
                  maxLength={100}
                  value={visibleForm.password}
                  aria-invalid={Boolean(fieldErrors.password)}
                  aria-describedby={`cf-admin-user-password-hint${fieldErrors.password ? ' cf-admin-user-password-error' : ''}`}
                  disabled={writeState === 'loading'}
                  onChange={e => change('password', e.target.value)}
                />
                <small id="cf-admin-user-password-hint">{message(locale, 'adminPasswordHint')}</small>
                {fieldErrors.password && (
                  <small id="cf-admin-user-password-error" role="alert">
                    {message(locale, fieldErrors.password)}
                  </small>
                )}
              </div>
            )}
            <div className="cf-admin-field">
              <label htmlFor="cf-admin-user-role">{message(locale, 'role')}</label>
              <select
                id="cf-admin-user-role"
                value={visibleForm.role}
                aria-invalid={Boolean(fieldErrors.role)}
                aria-describedby={fieldErrors.role ? 'cf-admin-user-role-error' : undefined}
                disabled={writeState === 'loading'}
                onChange={e => change('role', e.target.value as GlobalRole)}
              >
                {(['STUDENT', 'MENTOR', 'ADMIN', 'HEAD'] as const).map(role => (
                  <option key={role} value={role}>
                    {roleLabel(locale, role)}
                  </option>
                ))}
              </select>
              {fieldErrors.role && (
                <small id="cf-admin-user-role-error" role="alert">
                  {message(locale, fieldErrors.role)}
                </small>
              )}
            </div>
            <div className="cf-admin-field">
              <label htmlFor="cf-admin-user-locale">{message(locale, 'preferredLocale')}</label>
              <select
                id="cf-admin-user-locale"
                value={visibleForm.preferredLocale}
                aria-invalid={Boolean(fieldErrors.preferredLocale)}
                aria-describedby={fieldErrors.preferredLocale ? 'cf-admin-user-locale-error' : undefined}
                disabled={writeState === 'loading'}
                onChange={e => change('preferredLocale', e.target.value as Locale)}
              >
                {supportedLocales.map(code => (
                  <option key={code} value={code}>
                    {localeNames[code]}
                  </option>
                ))}
              </select>
              {fieldErrors.preferredLocale && (
                <small id="cf-admin-user-locale-error" role="alert">
                  {message(locale, fieldErrors.preferredLocale)}
                </small>
              )}
            </div>
            {visibleMode === 'edit' && (
              <div className="cf-admin-field">
                <label className="cf-admin-check" htmlFor="cf-admin-user-enabled">
                  <input
                    id="cf-admin-user-enabled"
                    type="checkbox"
                    checked={visibleForm.enabled}
                    disabled={writeState === 'loading'}
                    aria-invalid={Boolean(fieldErrors.enabled)}
                    aria-describedby={fieldErrors.enabled ? 'cf-admin-user-enabled-error' : undefined}
                    onChange={e => change('enabled', e.target.checked)}
                  />
                  {message(locale, 'adminEnabled')}
                </label>
                {fieldErrors.enabled && (
                  <small id="cf-admin-user-enabled-error" role="alert">
                    {message(locale, fieldErrors.enabled)}
                  </small>
                )}
              </div>
            )}
            {specific && <p role="alert">{message(locale, specific)}</p>}
            {writeState === 'unknown' && (
              <p role="alert">
                {message(locale, visibleMode === 'create' ? 'adminUnknownCreate' : 'adminUnknownChange')}{' '}
                <button type="button" onClick={() => void (visibleMode === 'create' ? load() : reconcile())}>
                  {message(locale, 'reload')}
                </button>
                {visibleMode === 'create' && (
                  <button type="button" onClick={startDifferent}>
                    {message(locale, 'adminStartDifferent')}
                  </button>
                )}
              </p>
            )}
            <RequestState
              state={writeState === 'unknown' ? 'ready' : writeState}
              retry={['error', 'conflict'].includes(writeState) ? reconcile : undefined}
            />
            {currentUser && writeState === 'conflict' && (
              <div className="cf-admin-current">
                <h3>{message(locale, 'adminCurrentValues')}</h3>
                <p>
                  {currentUser.firstName} {currentUser.lastName} · {currentUser.email} · {roleLabel(locale, currentUser.role)} ·{' '}
                  {message(locale, currentUser.enabled ? 'adminEnabled' : 'adminBlocked')}
                </p>
                <button
                  type="button"
                  onClick={() => {
                    setForm(fromUser(currentUser));
                    setTarget(currentUser);
                    if (accountId) draftState.delete(accountId, 'admin-user', String(currentUser.id));
                    setCurrentUser(undefined);
                    setWriteState('ready');
                    setFieldErrors({});
                  }}
                >
                  {message(locale, 'adminUseCurrent')}
                </button>
                <button
                  type="button"
                  onClick={() => {
                    const next = { ...visibleForm, expectedVersion: currentUser.version };
                    setForm(next);
                    setTarget(currentUser);
                    if (accountId) draftState.set(accountId, 'admin-user', String(currentUser.id), safeDraft(next));
                    setCurrentUser(undefined);
                    setWriteState('ready');
                    setFieldErrors({});
                  }}
                >
                  {message(locale, 'adminKeepEdits')}
                </button>
              </div>
            )}
            <div className="cf-admin-buttons">
              <button
                className="cf-primary"
                type="submit"
                disabled={writeState === 'loading' || writeState === 'conflict' || writeState === 'unknown' || unknownCreate}
              >
                {message(locale, 'adminSaveUser')}
              </button>
              <button type="button" onClick={close}>
                {message(locale, 'cancel')}
              </button>
            </div>
          </form>
        </section>
      )}
    </section>
  );
};
