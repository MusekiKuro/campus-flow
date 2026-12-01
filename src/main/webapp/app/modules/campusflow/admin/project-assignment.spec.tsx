import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, AdminUserDTO, PageAdminUserDTO, PageProjectSummaryDTO, ProjectSummaryDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { adminAnalyticsApi } from './admin-analytics-api';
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
  vi.spyOn(adminAnalyticsApi, 'mentors').mockRejectedValue(new Error('hints are optional'));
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
  it('sends the assigned queue and selected project status to the server', async () => {
    setup();
    await screen.findByText('Water quality');
    fireEvent.click(screen.getByRole('button', { name: 'Assigned' }));
    fireEvent.change(screen.getByLabelText('Project status'), { target: { value: 'IN_PROGRESS' } });
    await waitFor(() =>
      expect(projectAssignmentApi.listProjects).toHaveBeenLastCalledWith(
        0,
        { mentorAssigned: true, status: 'IN_PROGRESS' },
        expect.any(AbortSignal),
      ),
    );
  });

  it('shows each mentor workload next to the name in the dropdown', async () => {
    const load = (userId: number, activeCount: number, pendingReviewCount: number) => ({
      userId,
      firstName: '',
      lastName: '',
      assignedCount: 0,
      activeCount,
      pendingReviewCount,
      completedCount: 0,
      overdueCount: 0,
      problemCount: 0,
      initialReview: { sampleCount: 0 },
      finalReview: { sampleCount: 0 },
      calibration: { evaluatedCount: 0, sufficientSample: false },
    });
    vi.mocked(adminAnalyticsApi.mentors).mockResolvedValue({
      generatedAt: '2026-12-01T10:00:00Z',
      calibrationMinSample: 3,
      mentors: [load(22, 4, 1)],
      categories: [],
    });
    setup();
    const select = (await screen.findByLabelText('Assign mentor for Water quality')) as HTMLSelectElement;
    await waitFor(() =>
      expect(Array.from(select.options).map(option => option.textContent)).toContain('Dana Mentor (active: 4 · in review: 1)'),
    );
    // A mentor without a load row keeps the plain name.
    expect(Array.from(select.options).map(option => option.textContent)).toContain('Aliya Mentor');
  });

  it('keeps the plain names when the workload cannot be read', async () => {
    setup();
    const select = (await screen.findByLabelText('Assign mentor for Water quality')) as HTMLSelectElement;
    expect(Array.from(select.options).map(option => option.textContent)).toEqual(['Select a mentor', 'Dana Mentor', 'Aliya Mentor']);
  });

  it('confirms a successful assignment from server data after a lost response', async () => {
    vi.mocked(projectAssignmentApi.assign).mockRejectedValue(new Error('connection lost'));
    vi.mocked(projectAssignmentApi.summary).mockResolvedValue({
      ...summary,
      mentor: { id: 22, firstName: 'Dana', lastName: 'Mentor' },
      version: 5,
    });
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: '22' } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    expect(await screen.findByText('Mentor assignment confirmed.')).toBeTruthy();
    expect(projectAssignmentApi.assign).toHaveBeenCalledOnce();
  });

  it('shows a validation error without losing the mentor selection', async () => {
    vi.mocked(projectAssignmentApi.assign).mockRejectedValue({ isAxiosError: true, response: { status: 400 } });
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: '22' } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    expect(await screen.findByText('Select a mentor.')).toBeTruthy();
    expect((screen.getByLabelText('Assign mentor for Water quality') as HTMLSelectElement).value).toBe('22');
  });

  it('keeps the choice and lets the user check again if assignment readback fails', async () => {
    vi.mocked(projectAssignmentApi.assign).mockRejectedValue(new Error('connection lost'));
    vi.mocked(projectAssignmentApi.summary).mockRejectedValueOnce(new Error('read failed')).mockResolvedValue(summary);
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: '22' } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Check result' }));
    expect(await screen.findByText('The assignment did not change. You can retry.')).toBeTruthy();
    expect(projectAssignmentApi.assign).toHaveBeenCalledOnce();
    expect((screen.getByLabelText('Assign mentor for Water quality') as HTMLSelectElement).value).toBe('22');
  });

  it('disables assignment while there are no mentors available', async () => {
    vi.mocked(projectAssignmentApi.listMentors).mockResolvedValue(mentorPage([]));
    setup();
    expect(await screen.findByText('There are no available mentors.')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Change mentor' }) as HTMLButtonElement).disabled).toBe(true);
    expect(projectAssignmentApi.assign).not.toHaveBeenCalled();
  });

  it('shows an expired session when an assignment is rejected after the session ends', async () => {
    vi.mocked(projectAssignmentApi.assign).mockRejectedValue({ isAxiosError: true, response: { status: 401 } });
    setup();
    fireEvent.change(await screen.findByLabelText('Assign mentor for Water quality'), { target: { value: '22' } });
    fireEvent.click(screen.getByRole('button', { name: 'Change mentor' }));
    expect(await screen.findByText('Your session ended. Sign in again.')).toBeTruthy();
    expect(projectAssignmentApi.assign).toHaveBeenCalledOnce();
  });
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
