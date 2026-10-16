import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import type { AccountDTO, PageProjectSummaryDTO, ProjectDTO, ProjectSummaryDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { mentorApi } from './mentor-api';
import { InitialReviewActions, MentorProjects } from './index';

const mentor: AccountDTO = {
  id: 21,
  firstName: 'Aida',
  lastName: 'Mentor',
  email: 'aida@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const projectSummary: ProjectSummaryDTO = {
  id: 7,
  teamId: 3,
  teamName: 'Research team',
  categoryId: 4,
  title: 'Water quality',
  status: 'SUBMITTED',
  deadline: '2026-10-20',
  progressPercent: 0,
  version: 4,
};
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  mentorId: mentor.id,
  title: 'Water quality',
  description: 'Measure river quality.',
  status: 'SUBMITTED',
  startDate: '2026-10-12',
  deadline: '2026-10-20',
  createdByUserId: 31,
  problemFlag: false,
  submissionNumber: 1,
  version: 4,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const page = (content: ProjectSummaryDTO[], totalElements = content.length): PageProjectSummaryDTO => ({
  content,
  page: 0,
  size: 20,
  totalElements,
  totalPages: Math.ceil(totalElements / 20),
});
const setup = (ui: React.ReactNode) =>
  render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: { ...initialState, account: mentor, isAuthenticated: true, sessionHasBeenFetched: true },
          locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
        },
      })}
    >
      <MemoryRouter>{ui}</MemoryRouter>
    </Provider>,
  );

beforeEach(() => {
  vi.spyOn(mentorApi, 'listProjects').mockResolvedValue(page([projectSummary], 27));
  vi.spyOn(mentorApi, 'approve').mockResolvedValue({ ...project, status: 'APPROVED', version: 5 });
  vi.spyOn(mentorApi, 'reject').mockResolvedValue({ ...project, status: 'REJECTED', version: 5 });
  vi.spyOn(mentorApi, 'detail').mockResolvedValue(project);
});
afterEach(() => vi.restoreAllMocks());

describe('mentor project queues', () => {
  it('loads all assigned projects by default and reports the server total', async () => {
    setup(<MentorProjects queue="all" />);
    expect(await screen.findByText('Water quality')).toBeTruthy();
    expect(screen.getByText(/27/)).toBeTruthy();
    expect((screen.getByLabelText('Project status') as HTMLSelectElement).value).toBe('');
    await waitFor(() => expect(mentorApi.listProjects).toHaveBeenCalledWith(0, {}, expect.any(AbortSignal)));
  });

  it('applies a selected status through the server filter', async () => {
    setup(<MentorProjects queue="all" />);
    await screen.findByText('Water quality');
    fireEvent.change(screen.getByLabelText('Project status'), { target: { value: 'APPROVED' } });
    await waitFor(() => expect(mentorApi.listProjects).toHaveBeenCalledWith(0, { status: 'APPROVED' }, expect.any(AbortSignal)));
  });

  it('cancels an obsolete status read and ignores its late response', async () => {
    let resolveFirst!: (value: PageProjectSummaryDTO) => void;
    let firstSignal: AbortSignal | undefined;
    vi.spyOn(mentorApi, 'listProjects').mockImplementation((_page, filters, signal) => {
      if (!filters.status) {
        firstSignal = signal;
        return new Promise(resolve => {
          resolveFirst = resolve;
        });
      }
      return Promise.resolve(page([{ ...projectSummary, status: 'APPROVED' }], 1));
    });
    setup(<MentorProjects queue="all" />);
    await waitFor(() => expect(firstSignal).toBeTruthy());
    fireEvent.change(screen.getByLabelText('Project status'), { target: { value: 'APPROVED' } });
    expect(await screen.findByText('Water quality')).toBeTruthy();
    expect(firstSignal?.aborted).toBe(true);
    resolveFirst(page([{ ...projectSummary, title: 'Stale draft', status: 'DRAFT' }], 1));
    await waitFor(() => expect(screen.queryByText('Stale draft')).toBeNull());
  });

  it('loads SUBMITTED by default and exposes a separate REVIEW queue', async () => {
    setup(<MentorProjects queue="submitted" />);
    expect(await screen.findByText('Water quality')).toBeTruthy();
    await waitFor(() => expect(mentorApi.listProjects).toHaveBeenCalledWith(0, { status: 'SUBMITTED' }, expect.any(AbortSignal)));
    fireEvent.click(screen.getByRole('button', { name: 'Final evaluation' }));
    await waitFor(() => expect(mentorApi.listProjects).toHaveBeenCalledWith(0, { status: 'REVIEW' }, expect.any(AbortSignal)));
  });

  it('supports opening directly on REVIEW and links to the evaluation tab', async () => {
    vi.spyOn(mentorApi, 'listProjects').mockResolvedValue(page([{ ...projectSummary, status: 'REVIEW' }], 1));
    setup(<MentorProjects queue="review" />);
    await screen.findByRole('link', { name: /Water quality/i });
    const link = screen.getByRole('link', { name: 'Open evaluation' });
    expect(link.getAttribute('href')).toBe('/projects/7/evaluation');
    await waitFor(() => expect(mentorApi.listProjects).toHaveBeenCalledWith(0, { status: 'REVIEW' }, expect.any(AbortSignal)));
  });
});

describe('initial project review actions', () => {
  it('approves with the current version and without a reason field', async () => {
    setup(<InitialReviewActions project={project} onChanged={vi.fn()} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Approve project' }));
    await waitFor(() => expect(mentorApi.approve).toHaveBeenCalledWith(7, { expectedVersion: 4 }));
    expect(screen.queryByLabelText('Reason')).toBeNull();
  });

  it('requires a nonempty rejection reason and sends its trimmed value', async () => {
    setup(<InitialReviewActions project={project} onChanged={vi.fn()} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Reject project' }));
    expect(await screen.findByText('Enter a reason for rejection.')).toBeTruthy();
    expect(mentorApi.reject).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText('Rejection reason'), { target: { value: '  Add evidence  ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Reject project' }));
    await waitFor(() => expect(mentorApi.reject).toHaveBeenCalledWith(7, { expectedVersion: 4, reason: 'Add evidence' }));
  });

  it('keeps the rejection draft after a 409 and requires explicit reconciliation', async () => {
    vi.spyOn(mentorApi, 'reject').mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } });
    vi.spyOn(mentorApi, 'detail').mockResolvedValueOnce({ ...project, version: 5 });
    setup(<InitialReviewActions project={project} onChanged={vi.fn()} />);
    fireEvent.change(await screen.findByLabelText('Rejection reason'), { target: { value: 'Add evidence' } });
    fireEvent.click(screen.getByRole('button', { name: 'Reject project' }));
    expect(await screen.findByRole('button', { name: 'Use current project version' })).toBeTruthy();
    expect((screen.getByLabelText('Rejection reason') as HTMLTextAreaElement).value).toBe('Add evidence');
    fireEvent.click(screen.getByRole('button', { name: 'Use current project version' }));
    expect((screen.getByLabelText('Rejection reason') as HTMLTextAreaElement).value).toBe('Add evidence');
    fireEvent.click(screen.getByRole('button', { name: 'Reject project' }));
    await waitFor(() => expect(mentorApi.reject).toHaveBeenLastCalledWith(7, { expectedVersion: 5, reason: 'Add evidence' }));
  });

  it('does not offer actions to a mentor other than the assigned mentor', async () => {
    setup(<InitialReviewActions project={{ ...project, mentorId: 22 }} onChanged={vi.fn()} />);
    expect(await screen.findByText('You are not allowed to act on this project.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Approve project' })).toBeNull();
  });

  it('checks the project after an unknown write before allowing another attempt', async () => {
    vi.spyOn(mentorApi, 'approve')
      .mockRejectedValueOnce({ isAxiosError: true })
      .mockResolvedValueOnce({ ...project, status: 'APPROVED', version: 5 });
    vi.spyOn(mentorApi, 'detail').mockResolvedValueOnce(project);
    setup(<InitialReviewActions project={project} onChanged={vi.fn()} />);
    fireEvent.click(await screen.findByRole('button', { name: 'Approve project' }));
    await waitFor(() => expect(mentorApi.detail).toHaveBeenCalledWith(7, expect.any(AbortSignal)));
    expect(mentorApi.approve).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('The project status did not change. You can retry the action.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Approve project' }));
    await waitFor(() => expect(mentorApi.approve).toHaveBeenCalledTimes(2));
  });
});
