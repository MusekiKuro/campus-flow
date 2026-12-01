import React from 'react';
import { Link } from 'react-router';
import type { GlobalRole, Locale } from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { message, type MessageKey } from '../shared/locale';
import { DashboardPage } from '../dashboard/dashboard';
import { showcaseText } from '../showcase/showcase-copy';

const roleLinks: Record<GlobalRole, { to: string; label: MessageKey }[]> = {
  STUDENT: [
    { to: '/projects', label: 'projects' },
    { to: '/teams', label: 'teams' },
    { to: '/notifications', label: 'notifications' },
  ],
  MENTOR: [
    { to: '/mentor/projects', label: 'assignedProjects' },
    { to: '/mentor/reviews', label: 'mentorReviews' },
    { to: '/notifications', label: 'notifications' },
  ],
  HEAD: [
    { to: '/admin/analytics', label: 'adminAnalytics' },
    { to: '/projects', label: 'adminProjects' },
    { to: '/calendar', label: 'calendarNav' },
    { to: '/notifications', label: 'notifications' },
  ],
  ADMIN: [
    { to: '/admin/users', label: 'users' },
    { to: '/admin/invitations', label: 'invitations' },
    { to: '/admin/projects', label: 'adminProjects' },
    { to: '/admin/categories', label: 'categories' },
    { to: '/notifications', label: 'notifications' },
  ],
};

export const Overview = () => {
  const authenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return (
    <section className="cf-page cf-overview">
      <h1>{message(locale, authenticated ? 'overview' : 'welcome')}</h1>
      {!authenticated && <p>{message(locale, 'welcomeText')}</p>}
      {!authenticated && (
        <div className="cf-welcome-actions">
          <Link className="cf-primary" to="/login">
            {message(locale, 'login')}
          </Link>
          <Link to="/showcase">{showcaseText(locale, 'showcaseLink')}</Link>
        </div>
      )}
      {authenticated && role && (
        <nav className="cf-welcome-actions" aria-label={message(locale, 'navigation')}>
          {roleLinks[role].map((item, index) => (
            <Link className={index === 0 ? 'cf-primary' : undefined} key={item.to} to={item.to}>
              {message(locale, item.label)}
            </Link>
          ))}
        </nav>
      )}
      {authenticated && role && <DashboardPage />}
    </section>
  );
};
