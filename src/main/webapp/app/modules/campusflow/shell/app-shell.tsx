import React, { useEffect, useRef, useState } from 'react';
import { Link, NavLink, useLocation, useNavigate } from 'react-router';
import { Storage } from 'react-jhipster';
import { useAppDispatch, useAppSelector } from 'app/config/store';
import { accountUpdated, getAuthSessionEpoch, isAuthSessionCurrent, logout } from 'app/shared/reducers/authentication';
import { setLocale } from 'app/shared/reducers/locale';
import type { AccountDTO, GlobalRole, Locale, ProfileRequest } from 'app/shared/api/campusflow';
import { campusApi, requestState, type RequestState as State } from '../shared/api-client';
import { localeNames, message, type MessageKey, supportedLocales } from '../shared/locale';
import { RequestState } from './request-state';

type Item = { to: string; label: MessageKey };
type LocaleSaveOwner = { accountId: number; sessionEpoch: number };
const common: Item[] = [{ to: '/', label: 'overview' }];
export const navigationFor = (role?: GlobalRole): Item[] => {
  if (role === 'STUDENT')
    return [
      ...common,
      { to: '/projects', label: 'projects' },
      { to: '/my-tasks', label: 'myTasks' },
      { to: '/leader/task-reviews', label: 'leaderTaskReviews' },
      { to: '/teams', label: 'teams' },
      { to: '/teams/find', label: 'findTeam' },
    ];
  if (role === 'MENTOR')
    return [
      ...common,
      { to: '/mentor/projects', label: 'assignedProjects' },
      { to: '/mentor/reviews', label: 'mentorReviews' },
      { to: '/mentor/teams', label: 'mentorTeams' },
    ];
  if (role === 'ADMIN')
    return [
      ...common,
      { to: '/admin/users', label: 'users' },
      { to: '/admin/projects', label: 'adminProjects' },
      { to: '/admin/teams', label: 'adminTeams' },
      { to: '/admin/categories', label: 'categories' },
    ];
  return [];
};

export const AppShell = ({ children }: { children: React.ReactNode }) => {
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const location = useLocation();
  const account = useAppSelector(state => state.authentication.account);
  const isAuthenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [localeSaveStatus, setLocaleSaveStatus] = useState<State | 'saved'>('ready');
  const [localeChoice, setLocaleChoice] = useState<Locale>();
  const [localeServerAccount, setLocaleServerAccount] = useState<AccountDTO>();
  const [localeNeedsReconciliation, setLocaleNeedsReconciliation] = useState(false);
  const [localeSaveOwner, setLocaleSaveOwner] = useState<LocaleSaveOwner>();
  const [menuOpen, setMenuOpen] = useState(false);
  const menuButtonRef = useRef<HTMLButtonElement>(null);
  const mobileNavRef = useRef<HTMLElement>(null);
  const navItems = navigationFor(account.role);
  const active =
    navItems.find(item => item.to === location.pathname)?.label ||
    (location.pathname.includes('notifications') ? 'notifications' : location.pathname.includes('profile') ? 'profile' : 'overview');

  useEffect(() => {
    setLocaleSaveStatus('ready');
    setLocaleChoice(undefined);
    setLocaleServerAccount(undefined);
    setLocaleNeedsReconciliation(false);
    setLocaleSaveOwner(undefined);
  }, [account.id, isAuthenticated]);

  useEffect(() => {
    if (mobileNavRef.current?.contains(document.activeElement)) menuButtonRef.current?.focus();
    setMenuOpen(false);
  }, [location.pathname]);
  useEffect(() => {
    if (menuOpen) mobileNavRef.current?.querySelector<HTMLElement>('a')?.focus();
  }, [menuOpen]);
  const closeMenu = () => {
    setMenuOpen(false);
    menuButtonRef.current?.focus();
  };
  const onMenuKey = (event: React.KeyboardEvent) => {
    if (event.key === 'Escape') {
      event.preventDefault();
      closeMenu();
    }
    if (event.key !== 'Tab' || !mobileNavRef.current) return;
    const focusable = [...mobileNavRef.current.querySelectorAll<HTMLElement>('a, button')];
    if (event.shiftKey && document.activeElement === focusable[0]) {
      event.preventDefault();
      focusable.at(-1)?.focus();
    }
    if (!event.shiftKey && document.activeElement === focusable.at(-1)) {
      event.preventDefault();
      focusable[0]?.focus();
    }
  };
  const localeSaveOwnerIsCurrent = (owner: LocaleSaveOwner): boolean =>
    owner.accountId === account.id && isAuthenticated && isAuthSessionCurrent(owner.sessionEpoch);
  const applyLocaleChoice = async (next: Locale, baseAccount: AccountDTO, owner: LocaleSaveOwner) => {
    if (localeNeedsReconciliation || owner.accountId !== baseAccount.id || !localeSaveOwnerIsCurrent(owner)) return;
    const request: ProfileRequest = {
      firstName: baseAccount.firstName,
      lastName: baseAccount.lastName,
      email: baseAccount.email,
      preferredLocale: next,
      expectedVersion: baseAccount.version,
    };
    setLocaleChoice(next);
    setLocaleSaveOwner(owner);
    setLocaleSaveStatus('loading');
    setLocaleServerAccount(undefined);
    setLocaleNeedsReconciliation(false);
    try {
      const updated = await campusApi.updateAccount(request);
      if (!localeSaveOwnerIsCurrent(owner)) return;
      dispatch(accountUpdated({ account: updated, sessionEpoch: owner.sessionEpoch }));
      Storage.session.set('locale', next);
      await dispatch(setLocale(next));
      setLocaleSaveStatus('saved');
    } catch (error) {
      if (!localeSaveOwnerIsCurrent(owner)) return;
      const failure = requestState(error, true);
      if (failure !== 'unknown' && failure !== 'conflict') {
        setLocaleSaveStatus(failure);
        return;
      }
      setLocaleNeedsReconciliation(true);
      setLocaleSaveStatus('loading');
      try {
        const latest = await campusApi.account();
        if (!localeSaveOwnerIsCurrent(owner) || latest.id !== owner.accountId) return;
        dispatch(accountUpdated({ account: latest, sessionEpoch: owner.sessionEpoch }));
        setLocaleServerAccount(latest);
        setLocaleNeedsReconciliation(false);
        if (latest.preferredLocale === next) {
          Storage.session.set('locale', next);
          await dispatch(setLocale(next));
          setLocaleServerAccount(undefined);
          setLocaleSaveStatus('saved');
        } else setLocaleSaveStatus('conflict');
      } catch {
        if (localeSaveOwnerIsCurrent(owner)) setLocaleSaveStatus(failure);
      }
    }
  };
  const selectLocale = async (event: React.ChangeEvent<HTMLSelectElement>) => {
    if (localeSaveStatus === 'loading' || localeNeedsReconciliation) return;
    const next = event.target.value as Locale;
    setLocaleChoice(next);
    setLocaleServerAccount(undefined);
    if (!isAuthenticated) {
      Storage.session.set('locale', next);
      await dispatch(setLocale(next));
      setLocaleSaveStatus('ready');
      return;
    }
    const profile = account as AccountDTO;
    const owner = { accountId: profile.id, sessionEpoch: getAuthSessionEpoch() };
    setLocaleSaveStatus('loading');
    await dispatch(setLocale(next));
    if (!profile.id || typeof profile.version !== 'number') {
      setLocaleSaveStatus('error');
      return;
    }
    if (!localeSaveOwnerIsCurrent(owner)) return;
    void applyLocaleChoice(next, profile, owner);
  };
  const retryLocaleReconciliation = async () => {
    if (!localeChoice || !localeSaveOwner || !localeSaveOwnerIsCurrent(localeSaveOwner)) {
      setLocaleSaveStatus('ready');
      setLocaleChoice(undefined);
      setLocaleServerAccount(undefined);
      setLocaleNeedsReconciliation(false);
      setLocaleSaveOwner(undefined);
      return;
    }
    const unresolvedStatus = localeSaveStatus;
    setLocaleSaveStatus('loading');
    try {
      const latest = await campusApi.account();
      if (!localeSaveOwnerIsCurrent(localeSaveOwner) || latest.id !== localeSaveOwner.accountId) return;
      dispatch(accountUpdated({ account: latest, sessionEpoch: localeSaveOwner.sessionEpoch }));
      setLocaleServerAccount(latest);
      setLocaleNeedsReconciliation(false);
      if (latest.preferredLocale === localeChoice) {
        Storage.session.set('locale', localeChoice);
        await dispatch(setLocale(localeChoice));
        setLocaleServerAccount(undefined);
        setLocaleSaveStatus('saved');
      } else setLocaleSaveStatus('conflict');
    } catch {
      if (!localeSaveOwnerIsCurrent(localeSaveOwner)) return;
      setLocaleSaveStatus(unresolvedStatus);
    }
  };
  const retryLocaleSave = () => {
    if (
      localeChoice &&
      localeServerAccount &&
      localeSaveOwner &&
      localeServerAccount.id === localeSaveOwner.accountId &&
      localeSaveOwnerIsCurrent(localeSaveOwner)
    ) {
      void applyLocaleChoice(localeChoice, localeServerAccount, localeSaveOwner);
      return;
    }
    setLocaleSaveStatus('ready');
    setLocaleChoice(undefined);
    setLocaleServerAccount(undefined);
    setLocaleNeedsReconciliation(false);
    setLocaleSaveOwner(undefined);
  };
  const signOut = async () => {
    const revoked = await dispatch(logout());
    navigate('/login', { replace: true, state: { logout: revoked ? 'loggedOut' : 'logoutUnknown' } });
  };
  const skipToMain = (event: React.MouseEvent<HTMLAnchorElement>) => {
    event.preventDefault();
    navigate({ pathname: location.pathname, search: location.search, hash: '#cf-main' }, { replace: true });
    document.getElementById('cf-main')?.focus();
  };
  const nav = (
    <>
      {navItems.map(item => (
        <NavLink
          key={item.to}
          to={item.to}
          end={item.to === '/'}
          className={({ isActive }) => (isActive ? 'cf-nav-link active' : 'cf-nav-link')}
        >
          {message(locale, item.label)}
        </NavLink>
      ))}
      {isAuthenticated && (
        <NavLink to="/notifications" className={({ isActive }) => (isActive ? 'cf-nav-link active' : 'cf-nav-link')}>
          {message(locale, 'notifications')}
        </NavLink>
      )}
    </>
  );
  return (
    <div className="cf-app">
      <a className="cf-skip" href={`${location.pathname}${location.search}#cf-main`} onClick={skipToMain}>
        {message(locale, 'skip')}
      </a>
      {isAuthenticated && (
        <aside className="cf-sidebar" aria-label={message(locale, 'navigation')}>
          <Link className="cf-brand" to="/">
            CampusFlow
          </Link>
          <nav>{nav}</nav>
          <span className="cf-side-role">
            {message(locale, account.role === 'ADMIN' ? 'admin' : account.role === 'MENTOR' ? 'mentor' : 'student')}
          </span>
        </aside>
      )}
      <div className="cf-body">
        <header className="cf-topbar">
          {isAuthenticated && (
            <button
              className="cf-menu-button"
              type="button"
              ref={menuButtonRef}
              aria-expanded={menuOpen}
              aria-controls="cf-mobile-nav"
              onClick={() => setMenuOpen(value => !value)}
            >
              {message(locale, menuOpen ? 'closeMenu' : 'menu')}
            </button>
          )}
          {!isAuthenticated && (
            <Link className="cf-brand" to="/">
              CampusFlow
            </Link>
          )}
          <strong className="cf-section-name">{isAuthenticated ? message(locale, active) : ''}</strong>
          <div className="cf-top-actions">
            <label className="cf-language">
              <span>{message(locale, 'language')}</span>
              <select
                aria-label={message(locale, 'language')}
                value={locale}
                onChange={selectLocale}
                disabled={localeSaveStatus === 'loading' || localeNeedsReconciliation}
                aria-busy={localeSaveStatus === 'loading'}
              >
                {supportedLocales.map(key => (
                  <option key={key} value={key}>
                    {localeNames[key]}
                  </option>
                ))}
              </select>
            </label>
            {isAuthenticated && localeSaveStatus === 'saved' && <p role="status">{message(locale, 'languageSaved')}</p>}
            {isAuthenticated && localeSaveStatus !== 'ready' && localeSaveStatus !== 'saved' && (
              <>
                {localeSaveStatus === 'conflict' && localeServerAccount && !localeNeedsReconciliation ? (
                  <div className="cf-language-feedback">
                    <p role="alert">{message(locale, 'languageConflict')}</p>
                    <p>
                      {message(locale, 'languageCurrent')}: {localeNames[localeServerAccount.preferredLocale]}
                    </p>
                    <button type="button" className="cf-link-button" onClick={retryLocaleSave}>
                      {message(locale, 'saveLanguageAgain')}
                    </button>
                  </div>
                ) : localeSaveStatus === 'error' ? (
                  <p role="alert">{message(locale, 'languageSaveFailed')}</p>
                ) : (
                  <RequestState state={localeSaveStatus} retry={localeNeedsReconciliation ? retryLocaleReconciliation : undefined} />
                )}
              </>
            )}
            {isAuthenticated ? (
              <>
                <Link to="/notifications" className="cf-top-link">
                  {message(locale, 'notifications')}
                </Link>
                <Link to="/account/profile" className="cf-top-link">
                  {account.firstName || message(locale, 'profile')}
                </Link>
                <button type="button" className="cf-top-link cf-link-button" onClick={signOut}>
                  {message(locale, 'logout')}
                </button>
              </>
            ) : (
              <Link to="/login" className="cf-top-link">
                {message(locale, 'login')}
              </Link>
            )}
          </div>
        </header>
        {isAuthenticated && (
          <nav
            id="cf-mobile-nav"
            ref={mobileNavRef}
            className={menuOpen ? 'cf-mobile-nav open' : 'cf-mobile-nav'}
            aria-label={message(locale, 'navigation')}
            onKeyDown={onMenuKey}
            inert={!menuOpen}
          >
            {nav}
            <button type="button" className="cf-link-button" onClick={closeMenu}>
              {message(locale, 'closeMenu')}
            </button>
          </nav>
        )}
        <main id="cf-main" tabIndex={-1}>
          {children}
        </main>
      </div>
    </div>
  );
};
