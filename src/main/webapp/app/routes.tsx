import React from 'react';
import { Navigate, Route, useLocation } from 'react-router';
import ErrorBoundaryRoutes from 'app/shared/error/error-boundary-routes';
import { useAppSelector } from 'app/config/store';
import type { GlobalRole, Locale } from 'app/shared/api/campusflow';
import { message } from 'app/modules/campusflow/shared/locale';
import Login from 'app/modules/campusflow/account/login';
import Register from 'app/modules/campusflow/account/register';
import Profile from 'app/modules/campusflow/account/profile';
import Notifications from 'app/modules/campusflow/notifications/notifications';
import {
  NotificationMembershipRequestTarget,
  NotificationMilestoneTarget,
  NotificationTaskTarget,
} from 'app/modules/campusflow/notifications/notification-targets';
import { Overview } from 'app/modules/campusflow/shell/overview';
import { RequestState } from 'app/modules/campusflow/shell/request-state';
import { Logout } from 'app/modules/campusflow/account/logout';
import { TeamList } from 'app/modules/campusflow/teams/team-list';
import { TeamCatalog } from 'app/modules/campusflow/teams/team-catalog';
import { TeamDetail } from 'app/modules/campusflow/teams/team-detail';
import { Users } from 'app/modules/campusflow/admin/users';
import { Categories } from 'app/modules/campusflow/admin/categories';
import { MilestoneTemplates } from 'app/modules/campusflow/admin/templates';
import { AdminAnalytics } from 'app/modules/campusflow/admin/admin-analytics';
import { AdminProjectAssignments } from 'app/modules/campusflow/admin/project-assignments';
import { AdminTeams } from 'app/modules/campusflow/admin/admin-teams';
import { Invitations } from 'app/modules/campusflow/admin/invitations';
import { MentorAnalyticsPage, MentorProjects, MentorTeamsPage } from 'app/modules/campusflow/mentor';
import { ProjectForm } from 'app/modules/campusflow/projects/project-form';
import { ProjectList } from 'app/modules/campusflow/projects/project-list';
import { DefenseSheetPage } from 'app/modules/campusflow/projects/defense-sheet';
import { ShowcaseDetailPage, ShowcaseListPage } from 'app/modules/campusflow/showcase/showcase-pages';
import { ProjectRedirect, ProjectWorkspace } from 'app/modules/campusflow/projects/project-workspace';
import { MyTasks, LeaderTaskReviews } from 'app/modules/campusflow/tasks/my-tasks';
import { CalendarPage, MentorSchedulePage } from 'app/modules/campusflow/calendar';

const Access = ({ children, roles }: { children: React.ReactNode; roles?: GlobalRole[] }) => {
  const location = useLocation();
  const auth = useAppSelector(state => state.authentication);
  if (!auth.sessionHasBeenFetched) return <RequestState state="loading" />;
  if (!auth.isAuthenticated) return <Navigate to="/login" state={{ from: `${location.pathname}${location.search}` }} replace />;
  if (roles && (!auth.account.role || !roles.includes(auth.account.role))) return <RequestState state="denied" />;
  return <>{children}</>;
};
const Pending = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  return (
    <section className="cf-page">
      <h1>{message(locale, 'noServerFeature')}</h1>
    </section>
  );
};
const AppRoutes = () => (
  <div className="view-routes">
    <ErrorBoundaryRoutes>
      <Route index element={<Overview />} />
      <Route path="login" element={<Login />} />
      <Route path="logout" element={<Logout />} />
      <Route path="account/register" element={<Register />} />
      <Route path="register" element={<Register />} />
      <Route path="showcase" element={<ShowcaseListPage />} />
      <Route path="showcase/:id" element={<ShowcaseDetailPage />} />
      <Route
        path="account/profile"
        element={
          <Access>
            <Profile />
          </Access>
        }
      />
      <Route
        path="notifications"
        element={
          <Access>
            <Notifications />
          </Access>
        }
      />
      <Route
        path="notifications/membership-request/:id"
        element={
          <Access>
            <NotificationMembershipRequestTarget />
          </Access>
        }
      />
      <Route
        path="tasks/:id"
        element={
          <Access>
            <NotificationTaskTarget />
          </Access>
        }
      />
      <Route
        path="milestones/:id"
        element={
          <Access>
            <NotificationMilestoneTarget />
          </Access>
        }
      />
      <Route
        path="projects"
        element={
          <Access roles={['STUDENT', 'HEAD']}>
            <ProjectList />
          </Access>
        }
      />
      <Route
        path="projects/new"
        element={
          <Access roles={['STUDENT']}>
            <ProjectForm />
          </Access>
        }
      />
      <Route
        path="projects/:id/edit"
        element={
          <Access roles={['STUDENT']}>
            <ProjectForm />
          </Access>
        }
      />
      <Route
        path="projects/:id"
        element={
          <Access>
            <ProjectRedirect />
          </Access>
        }
      />
      <Route
        path="projects/:id/defense-sheet"
        element={
          <Access>
            <DefenseSheetPage />
          </Access>
        }
      />
      <Route
        path="projects/:id/:tab"
        element={
          <Access>
            <ProjectWorkspace />
          </Access>
        }
      />
      <Route
        path="projects/*"
        element={
          <Access>
            <RequestState state="denied" />
          </Access>
        }
      />
      <Route
        path="mentor"
        element={
          <Access roles={['MENTOR']}>
            <Navigate to="/mentor/projects" replace />
          </Access>
        }
      />
      <Route
        path="mentor/projects"
        element={
          <Access roles={['MENTOR']}>
            <MentorProjects queue="all" />
          </Access>
        }
      />
      <Route
        path="mentor/reviews"
        element={
          <Access roles={['MENTOR']}>
            <MentorProjects queue="submitted" />
          </Access>
        }
      />
      <Route
        path="mentor/teams"
        element={
          <Access roles={['MENTOR']}>
            <MentorTeamsPage />
          </Access>
        }
      />
      <Route
        path="mentor/analytics"
        element={
          <Access roles={['MENTOR']}>
            <MentorAnalyticsPage />
          </Access>
        }
      />
      <Route
        path="mentor/schedule"
        element={
          <Access roles={['MENTOR']}>
            <MentorSchedulePage />
          </Access>
        }
      />
      <Route
        path="calendar"
        element={
          <Access roles={['STUDENT', 'MENTOR', 'HEAD']}>
            <CalendarPage />
          </Access>
        }
      />
      <Route
        path="my-tasks"
        element={
          <Access roles={['STUDENT']}>
            <MyTasks />
          </Access>
        }
      />
      <Route
        path="leader/task-reviews"
        element={
          <Access roles={['STUDENT']}>
            <LeaderTaskReviews />
          </Access>
        }
      />
      <Route
        path="teams"
        element={
          <Access roles={['STUDENT']}>
            <TeamList />
          </Access>
        }
      />
      <Route
        path="teams/find"
        element={
          <Access roles={['STUDENT']}>
            <TeamCatalog />
          </Access>
        }
      />
      <Route
        path="teams/:id"
        element={
          <Access roles={['STUDENT']}>
            <TeamDetail />
          </Access>
        }
      />
      <Route
        path="mentor/*"
        element={
          <Access roles={['MENTOR']}>
            <Pending />
          </Access>
        }
      />
      <Route
        path="admin/users"
        element={
          <Access roles={['ADMIN']}>
            <Users />
          </Access>
        }
      />
      <Route
        path="admin/invitations"
        element={
          <Access roles={['ADMIN']}>
            <Invitations />
          </Access>
        }
      />
      <Route
        path="admin/categories"
        element={
          <Access roles={['ADMIN']}>
            <Categories />
          </Access>
        }
      />
      <Route
        path="admin/templates"
        element={
          <Access roles={['ADMIN']}>
            <MilestoneTemplates />
          </Access>
        }
      />
      <Route
        path="admin/analytics"
        element={
          <Access roles={['ADMIN', 'HEAD']}>
            <AdminAnalytics />
          </Access>
        }
      />
      <Route
        path="head/mentors/:mentorId/analytics"
        element={
          <Access roles={['HEAD']}>
            <MentorAnalyticsPage />
          </Access>
        }
      />
      <Route
        path="admin/projects"
        element={
          <Access roles={['ADMIN']}>
            <AdminProjectAssignments />
          </Access>
        }
      />
      <Route
        path="admin/teams"
        element={
          <Access roles={['ADMIN']}>
            <AdminTeams />
          </Access>
        }
      />
      <Route
        path="admin/*"
        element={
          <Access roles={['ADMIN']}>
            <Pending />
          </Access>
        }
      />
      <Route path="*" element={<RequestState state="denied" />} />
    </ErrorBoundaryRoutes>
  </div>
);
export default AppRoutes;
