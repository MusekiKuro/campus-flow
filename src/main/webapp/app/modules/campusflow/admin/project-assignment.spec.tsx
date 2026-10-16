import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, AdminUserDTO, PageAdminUserDTO, PageProjectSummaryDTO, ProjectSummaryDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { projectAssignmentApi } from './project-assignment-api';
import { AdminProjectAssignments } from './project-assignments';

const admin: AccountDTO = {
  id: 1,
  firstName: 'Admin',
  lastName: 'User',
  email: 'admin@example.test',
  role: 'ADMIN',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const mentor: AdminUserDTO = {
  id: 22,
  firstName: 'Dana',
  lastName: 'Mentor',
  email: 'dana@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
  createdAt: '2026-10-10T08:00:00Z',
};
const otherMentor: AdminUserDTO = { ...mentor, id: 23, firstName: 'Aliya', lastName: 'Mentor' };
const summary: ProjectSummaryDTO = {
  id: 7,
  teamId: 3,
  teamName: 'Research team',
  categoryId: 4,
  title: 'Water quality',
  status: 'APPROVED',
  mentor: { id: 99, firstName: 'Current', lastName: 'Mentor' },
  deadline: '2026-10-20',
  progressPercent: 0,
  version: 4,
};
const projectsPage = (content: ProjectSummaryDTO[], page = 0, totalElements = content.length): PageProjectSummaryDTO => ({
  content,
  page,
  size: 20,
  totalElements,
  totalPages: Math.ceil(totalElements / 20),
});
const mentorPage = (content: AdminUserDTO[], page = 0, totalElements = content.length): PageAdminUserDTO => ({
  content,
  page,
  size: 20,
  totalElements,
  totalPages: Math.ceil(totalElements / 20),
});
const setup = () =>
  render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: { ...initialState, account: admin, isAuthenticated: true, sessionHasBeenFetched: true },
          locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
        },
      })}
    >
      <AdminProjectAssignments />
    </Provider>,
  );

beforeEach(() => {
  vi.spyOn(projectAssignmentApi, 'listProjects').mockResolvedValue(projectsPage([summary]));
  vi.spyOn(projectAssignmentApi, 'listMentors').mockResolvedValue(mentorPage([mentor, otherMentor]));
  vi.spyOn(projectAssignmentApi, 'summary').mockResolvedValue(summary);
  vi.spyOn(projectAssignmentApi, 'assign').mockResolvedValue({
    ...summary,
    mentor: { id: mentor.id, firstName: mentor.firstName, lastName: mentor.lastName },
    version: 5,
  });
});
afterEach(() => vi.restoreAllMocks());

describe('admin project mentor assignment', () => {
  it('loads the unassigned queue with the server filter and supports server-side search', async () => {
    vi.spyOn(projectAssignmentApi, 'listProjects').mockResolvedValue(projectsPage([{ ...summary, mentor: undefined }], 0, 27));
    setup();
    expect(await screen.findByText('Water quality')).toBeTruthy();
    expect(screen.getByText('27 projects')).toBeTruthy();
    await waitFor(() =>
      expect(projectAssignmentApi.listProjects).toHaveBeenCalledWith(0, { mentorAssigned: false }, expect.any(AbortSignal)),
    );
    fireEvent.change(screen.getByLabelText('Search projects'), { target: { value: 'water' } });
    fireEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() =>
      expect(projectAssignmentApi.listProjects).toHaveBeenLastCalledWith(
        0,
        { mentorAssigned: false, search: 'water' },
        expect.any(AbortSignal),
      ),
    );
  });

  it('uses server pagination for projects and mentor choices', async () => {
    vi.spyOn(projectAssignmentApi, 'listProjects').mockResolvedValue(projectsPage([summary], 0, 21));
    vi.spyOn(projectAssignmentApi, 'listMentors')
      .mockResolvedValueOnce(mentorPage([mentor], 0, 21))
      .mockResolvedValueOnce(mentorPage([otherMentor], 1, 21));
    setup();
    expect(await screen.findByText('Water quality')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Next projects page' }));
    await waitFor(() => expect(projectAssignmentApi.listProjects).toHaveBeenLastCalledWith(1, expect.anything(), expect.any(AbortSignal)));
    fireEvent.click(screen.getByRole('button', { name: 'Next mentor page' }));
    expect(await screen.findByRole('option', { name: 'Aliya Mentor' })).toBeTruthy();
    await waitFor(() => expect(projectAssignmentApi.listMentors).toHaveBeenLastCalledWith(1, expect.any(AbortSignal)));
  });

  it('shows the actual current mentor without preselecting them as a new assignment', async () => {
    setup();
    expect(await screen.findByText('Current Mentor')).toBeTruthy();
    expect((screen.getByLabelText('Assign mentor for Water quality') as HTMLSelectElement).value).toBe('');
  });

  it('assigns the selected mentor using the project version', async () => {
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: String(mentor.id) } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    await waitFor(() => expect(projectAssignmentApi.assign).toHaveBeenCalledWith(7, { mentorId: 22, expectedVersion: 4 }));
  });

  it('keeps the selected mentor through a 409 and explicit reconciliation', async () => {
    vi.spyOn(projectAssignmentApi, 'assign').mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } });
    vi.spyOn(projectAssignmentApi, 'summary').mockResolvedValueOnce({ ...summary, version: 5 });
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: String(mentor.id) } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Use current project version' }));
    expect((screen.getByLabelText('Assign mentor for Water quality') as HTMLSelectElement).value).toBe(String(mentor.id));
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    await waitFor(() => expect(projectAssignmentApi.assign).toHaveBeenLastCalledWith(7, { mentorId: 22, expectedVersion: 5 }));
  });

  it('checks the assignment outcome before allowing a retry after a network error', async () => {
    vi.spyOn(projectAssignmentApi, 'assign').mockRejectedValueOnce({ isAxiosError: true });
    vi.spyOn(projectAssignmentApi, 'summary').mockResolvedValueOnce(summary);
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: String(mentor.id) } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    await waitFor(() => expect(projectAssignmentApi.summary).toHaveBeenCalledWith(7, expect.any(AbortSignal)));
    expect(projectAssignmentApi.assign).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('The assignment did not change. You can retry.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    await waitFor(() => expect(projectAssignmentApi.assign).toHaveBeenCalledTimes(2));
  });

  it('keeps completed projects read-only', async () => {
    vi.spyOn(projectAssignmentApi, 'listProjects').mockResolvedValue(projectsPage([{ ...summary, status: 'COMPLETED' }]));
    setup();
    expect(await screen.findByText('Water quality')).toBeTruthy();
    expect(screen.queryByLabelText('Assign mentor for Water quality')).toBeNull();
    expect(screen.getByText('Completed projects cannot be reassigned.')).toBeTruthy();
  });
});
