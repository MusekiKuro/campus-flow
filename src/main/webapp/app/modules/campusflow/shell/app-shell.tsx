import React, { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router';
import { Storage } from 'react-jhipster';
import { useAppDispatch, useAppSelector } from 'app/config/store';
import { accountUpdated, getAuthSessionEpoch, isAuthSessionCurrent, logout } from 'app/shared/reducers/authentication';
import { setLocale } from 'app/shared/reducers/locale';
import type { AccountDTO, GlobalRole, Locale, ProfileRequest } from 'app/shared/api/campusflow';
import { campusApi, requestState, type RequestState as State } from '../shared/api-client';
import { localeNames, message, type MessageKey, supportedLocales } from '../shared/locale';
import { RequestState } from './request-state';
import { CfBrandMark, CfIcon, type CfIconName } from '../shared/cf-icon';
import { showcaseText } from '../showcase/showcase-copy';

type Item = { to: string; label: MessageKey };
type LocaleSaveOwner = { accountId: number; sessionEpoch: number };
const common: Item[] = [{ to: '/', label: 'overview' }];
const sidebarStorageKey = 'campusflow.sidebar.collapsed';
const isNavRoute = (path: string, to: string): boolean => path === to || (to !== '/' && path.startsWith(`${to}/`));
const readSidebarPreference = (): boolean => {
  try {
    return window.localStorage.getItem(sidebarStorageKey) === 'true';
  } catch {
    return false;
  }
};
const navIcon = (label: MessageKey): CfIconName => {
  if (label === 'overview') return 'home';
  if (label === 'myTasks') return 'tasks';
  if (label === 'leaderTaskReviews' || label === 'mentorReviews') return 'review';
  if (label === 'findTeam') return 'search';
  if (label === 'teams' || label === 'mentorTeams' || label === 'adminTeams' || label === 'users' || label === 'invitations')
    return 'users';
  if (label === 'notifications') return 'bell';
  if (label === 'categories') return 'grid';
  if (label === 'mentorAnalytics') return 'chart';
  if (label === 'calendarNav' || label === 'mentorScheduleNav') return 'calendar';
  return 'folder';
};
export const navigationFor = (role?: GlobalRole): Item[] => {
  if (role === 'STUDENT')
    return [
      ...common,
      { to: '/projects', label: 'projects' },
      { to: '/my-tasks', label: 'myTasks' },
      { to: '/calendar', label: 'calendarNav' },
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
      { to: '/mentor/analytics', label: 'mentorAnalytics' },
      { to: '/calendar', label: 'calendarNav' },
      { to: '/mentor/schedule', label: 'mentorScheduleNav' },
    ];
  if (role === 'HEAD')
    return [
      ...common,
      { to: '/projects', label: 'adminProjects' },
      { to: '/calendar', label: 'calendarNav' },
      { to: '/admin/analytics', label: 'adminAnalytics' },
    ];
  if (role === 'ADMIN')
    return [
      ...common,
      { to: '/admin/users', label: 'users' },
      { to: '/admin/invitations', label: 'invitations' },
      { to: '/admin/projects', label: 'adminProjects' },
      { to: '/admin/teams', label: 'adminTeams' },
      { to: '/admin/categories', label: 'categories' },
      { to: '/admin/templates', label: 'milestoneTemplates' },
      { to: '/admin/analytics', label: 'adminAnalytics' },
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
  const [sidebarCollapsed, setSidebarCollapsed] = useState(readSidebarPreference);
  const menuButtonRef = useRef<HTMLButtonElement>(null);
  const sidebarRef = useRef<HTMLElement>(null);
  const sidebarFocusRef = useRef(false);
  const mobileNavRef = useRef<HTMLElement>(null);
  const focusMainAfterResizeRef = useRef(false);
  const navItems = navigationFor(account.role);
  const toggleSidebar = () => {
    setSidebarCollapsed(value => {
      const next = !value;
      try {
        window.localStorage.setItem(sidebarStorageKey, String(next));
      } catch {
        // The current session still responds to the toggle when storage is unavailable.
      }
      return next;
    });
  };
  const activeItem = navItems
    .filter(item => isNavRoute(location.pathname, item.to))
    .sort((left, right) => right.to.length - left.to.length)[0];
  const notificationsActive = isNavRoute(location.pathname, '/notifications');
  const active =
    activeItem?.label || (notificationsActive ? 'notifications' : location.pathname.includes('profile') ? 'profile' : 'overview');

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
  }, [location.pathname, location.search]);
  useEffect(() => {
    if (menuOpen) mobileNavRef.current?.querySelector<HTMLElement>('a')?.focus();
    else if (focusMainAfterResizeRef.current) {
      focusMainAfterResizeRef.current = false;
      document.getElementById('cf-main')?.focus();
    }
  }, [menuOpen]);
  useEffect(() => {
    const desktop = window.matchMedia?.('(min-width: 901px)');
    if (!desktop) return;
    const onDesktop = (event: MediaQueryListEvent) => {
      if (!event.matches) {
        if (sidebarRef.current?.contains(document.activeElement) || sidebarFocusRef.current) menuButtonRef.current?.focus();
        return;
      }
      focusMainAfterResizeRef.current = Boolean(mobileNavRef.current?.contains(document.activeElement));
      setMenuOpen(false);
    };
    desktop.addEventListener('change', onDesktop);
    return () => desktop.removeEventListener('change', onDesktop);
  }, []);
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
        <Link
          key={item.to}
          to={item.to}
          className={activeItem?.to === item.to ? 'cf-nav-link active' : 'cf-nav-link'}
          aria-current={activeItem?.to === item.to ? 'page' : undefined}
          aria-label={message(locale, item.label)}
          data-tooltip={message(locale, item.label)}
        >
          <CfIcon name={navIcon(item.label)} />
          <span className="cf-nav-label">{message(locale, item.label)}</span>
        </Link>
      ))}
      {isAuthenticated && (
        <Link
          to="/notifications"
          className={notificationsActive ? 'cf-nav-link active' : 'cf-nav-link'}
          aria-current={notificationsActive ? 'page' : undefined}
          aria-label={message(locale, 'notifications')}
          data-tooltip={message(locale, 'notifications')}
        >
          <CfIcon name="bell" />
          <span className="cf-nav-label">{message(locale, 'notifications')}</span>
        </Link>
      )}
    </>
  );
  return (
    <div className="cf-app" onFocusCapture={event => (sidebarFocusRef.current = Boolean(sidebarRef.current?.contains(event.target)))}>
      <a className="cf-skip" href={`${location.pathname}${location.search}#cf-main`} onClick={skipToMain}>
        {message(locale, 'skip')}
      </a>
      {isAuthenticated && (
        <aside
          ref={sidebarRef}
          className={sidebarCollapsed ? 'cf-sidebar collapsed' : 'cf-sidebar'}
          aria-label={message(locale, 'navigation')}
        >
          <div className="cf-sidebar-head">
            <Link className="cf-brand" to="/" aria-label="CampusFlow">
              <CfBrandMark />
              <span>CampusFlow</span>
            </Link>
            <button
              className="cf-sidebar-toggle"
              type="button"
              aria-label={message(locale, sidebarCollapsed ? 'expandSidebar' : 'collapseSidebar')}
              aria-expanded={!sidebarCollapsed}
              aria-controls="cf-desktop-nav"
              onClick={toggleSidebar}
            >
              <CfIcon name={sidebarCollapsed ? 'chevron-right' : 'chevron-left'} size={20} />
            </button>
          </div>
          <nav id="cf-desktop-nav">{nav}</nav>
          <span className="cf-side-role">
            {message(
              locale,
              account.role === 'ADMIN' ? 'admin' : account.role === 'HEAD' ? 'head' : account.role === 'MENTOR' ? 'mentor' : 'student',
            )}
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
              <CfIcon name={menuOpen ? 'close' : 'menu'} />
              <span>{message(locale, menuOpen ? 'closeMenu' : 'menu')}</span>
            </button>
          )}
          {!isAuthenticated && (
            <Link className="cf-brand" to="/">
              <CfBrandMark />
              <span>CampusFlow</span>
            </Link>
          )}
          <strong className="cf-section-name">{isAuthenticated ? message(locale, active) : ''}</strong>
          <div className="cf-top-actions" inert={menuOpen}>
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
            <Link to="/showcase" className="cf-top-link">
              <CfIcon name="grid" size={21} />
              <span>{showcaseText(locale, 'nav')}</span>
            </Link>
            {isAuthenticated ? (
              <>
                <Link to="/notifications" className="cf-top-link">
                  <CfIcon name="bell" size={21} />
                  <span>{message(locale, 'notifications')}</span>
                </Link>
                <Link to="/account/profile" className="cf-top-link">
                  <span className="cf-avatar" aria-hidden="true">
                    {(account.firstName || account.email || '?').slice(0, 1).toLocaleUpperCase()}
                  </span>
                  <span>{account.firstName || message(locale, 'profile')}</span>
                </Link>
                <button type="button" className="cf-top-link cf-link-button" onClick={signOut}>
                  <CfIcon name="logout" size={19} />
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
          <>
            {menuOpen && <div className="cf-mobile-backdrop" onClick={closeMenu} aria-hidden="true" />}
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
          </>
        )}
        <main id="cf-main" tabIndex={-1} inert={menuOpen}>
          {children}
        </main>
      </div>
    </div>
  );
};
