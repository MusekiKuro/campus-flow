import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, MilestoneDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { milestoneApi } from './milestone-api';
import { MilestoneTimeline } from './milestone-timeline';
import { canManageMilestones, canMentorCheck, milestoneActionFor } from './milestone-policy';

const student: AccountDTO = {
  id: 11,
  firstName: 'Aida',
  lastName: 'Leader',
  email: 'aida@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const mentor: AccountDTO = {
  id: 22,
  firstName: 'Mira',
  lastName: 'Mentor',
  email: 'mira@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  mentorId: mentor.id,
  title: 'Materials study',
  description: 'Study project',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-11-30',
  createdByUserId: student.id,
  problemFlag: false,
  submissionNumber: 0,
  version: 2,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};

const makeMilestone = (id: number, overrides: Partial<MilestoneDTO> = {}): MilestoneDTO => ({
  id,
  projectId: project.id,
  title: `Stage ${id}`,
  description: 'Recorded project work.',
  deadline: '2026-10-25',
  status: 'NOT_STARTED',
  overdue: false,
  version: 1,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
  ...overrides,
});

const setup = (options: { account?: AccountDTO; isLeader?: boolean; project?: ProjectDTO; milestoneIdQuery?: string } = {}) => {
  const account = options.account ?? student;
  const currentProject = options.project ?? project;
  const onChanged = vi.fn();
  draftState.activate(account.id);
  const view = render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
          locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
        },
      })}
    >
      <MilestoneTimeline
        project={currentProject}
        isLeader={options.isLeader ?? true}
        onChanged={onChanged}
        milestoneIdQuery={options.milestoneIdQuery}
      />
    </Provider>,
  );
  return { ...view, onChanged };
};

beforeEach(() => {
  vi.spyOn(milestoneApi, 'list').mockResolvedValue([makeMilestone(31)]);
  vi.spyOn(milestoneApi, 'get').mockResolvedValue(makeMilestone(31));
  vi.spyOn(milestoneApi, 'create').mockResolvedValue(makeMilestone(32));
  vi.spyOn(milestoneApi, 'update').mockResolvedValue(makeMilestone(31, { version: 2 }));
  vi.spyOn(milestoneApi, 'remove').mockResolvedValue();
  vi.spyOn(milestoneApi, 'action').mockResolvedValue(makeMilestone(31, { status: 'IN_PROGRESS', version: 2 }));
  vi.spyOn(milestoneApi, 'check').mockResolvedValue(
    makeMilestone(31, {
      status: 'COMPLETED',
      version: 2,
      checkedAt: '2026-10-13T07:00:00Z',
      checkedBy: { id: mentor.id, firstName: mentor.firstName, lastName: mentor.lastName },
      checkRemarks: 'Measured values match the submitted result.',
    }),
  );
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  draftState.clear();
});

describe('milestone timeline', () => {
  it('requires confirmation before deleting a milestone and sends its current version', async () => {
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Delete milestone' }));
    expect(milestoneApi.remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm deletion' }));
    await waitFor(() => expect(milestoneApi.remove).toHaveBeenCalledWith(31, 1));
    expect(await screen.findByText('Milestone deleted.')).toBeTruthy();
    expect(onChanged).toHaveBeenCalledOnce();
  });

  it('keeps a milestone visible and blocks retries when the delete result is unknown', async () => {
    vi.mocked(milestoneApi.remove).mockRejectedValue({ isAxiosError: true, response: { status: 500 } });
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Delete milestone' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm deletion' }));
    expect(await screen.findByText('The delete result is unknown. Refresh the full list before choosing what to do next.')).toBeTruthy();
    expect(screen.getAllByText('Stage 31').length).toBeGreaterThan(0);
    expect(onChanged).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Refresh the milestone list' }));
    expect(await screen.findByText(/server still has the version you edited/i)).toBeTruthy();
    expect(milestoneApi.remove).toHaveBeenCalledOnce();
  });

  it('asks for acknowledgement if an uncertain deletion is no longer visible in the refreshed list', async () => {
    vi.mocked(milestoneApi.list)
      .mockResolvedValueOnce([makeMilestone(31)])
      .mockResolvedValueOnce([]);
    vi.mocked(milestoneApi.remove).mockRejectedValue(new Error('connection lost'));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Delete milestone' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm deletion' }));
    await screen.findByText(/delete result is unknown/i);
    fireEvent.click(screen.getByRole('button', { name: 'Refresh the milestone list' }));
    expect(await screen.findByRole('button', { name: 'I reviewed the current server state' })).toBeTruthy();
    expect(milestoneApi.remove).toHaveBeenCalledOnce();
  });

  it('shows an error and lets the user retry loading milestones', async () => {
    vi.mocked(milestoneApi.list).mockRejectedValueOnce({ isAxiosError: true, response: { status: 500 } });
    setup();
    expect(await screen.findByText('Milestones could not be loaded.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect((await screen.findAllByText('Stage 31')).length).toBeGreaterThan(0);
  });

  it('rejects milestone data belonging to a different project', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValue([makeMilestone(31, { projectId: 999 })]);
    setup();
    expect(await screen.findByText('Milestones could not be loaded.')).toBeTruthy();
    expect(screen.queryByText('Stage 31')).toBeNull();
  });

  it('shows server validation errors and preserves the milestone draft', async () => {
    vi.mocked(milestoneApi.update).mockRejectedValue({
      isAxiosError: true,
      response: { status: 400, data: { fieldErrors: [{ field: 'title', code: 'required' }] } },
    });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Keep this title' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Fix the milestone.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    expect(await screen.findByText('This field is required.')).toBeTruthy();
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Keep this title');
    expect(milestoneApi.update).toHaveBeenCalledOnce();
  });

  it('requires a reason before completing an in-progress milestone', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValue([makeMilestone(31, { status: 'IN_PROGRESS' })]);
    vi.mocked(milestoneApi.action).mockResolvedValue(makeMilestone(31, { status: 'COMPLETED', version: 2 }));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Mark completed' }));
    fireEvent.click(screen.getAllByRole('button', { name: 'Mark completed' }).at(-1)!);
    expect(await screen.findByText('Enter a reason to continue.')).toBeTruthy();
    expect(milestoneApi.action).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Work is finished.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Mark completed' }).at(-1)!);
    await waitFor(() =>
      expect(milestoneApi.action).toHaveBeenCalledWith(31, 'complete', { expectedVersion: 1, reason: 'Work is finished.' }),
    );
  });

  it('does not update a milestone when the server rejects a status change', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue({ isAxiosError: true, response: { status: 400 } });
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Start work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    expect(await screen.findByText('The change could not be saved.')).toBeTruthy();
    expect(onChanged).not.toHaveBeenCalled();
    expect(milestoneApi.action).toHaveBeenCalledOnce();
  });

  it('confirms an uncertain milestone action from the refreshed server state', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockResolvedValue(makeMilestone(31, { status: 'IN_PROGRESS', version: 2 }));
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Start the work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(await screen.findByText('Milestone status updated.')).toBeTruthy();
    expect(milestoneApi.action).toHaveBeenCalledOnce();
    expect(onChanged).toHaveBeenCalledOnce();
  });

  it('confirms an uncertain mentor check only if the server recorded the same mentor and remarks', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValue([makeMilestone(31, { status: 'COMPLETED' })]);
    vi.mocked(milestoneApi.check).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockResolvedValue(
      makeMilestone(31, {
        status: 'COMPLETED',
        version: 2,
        checkedBy: { id: mentor.id, firstName: mentor.firstName, lastName: mentor.lastName },
        checkedAt: '2026-10-13T07:00:00Z',
        checkRemarks: 'Review complete.',
      }),
    );
    const { onChanged } = setup({ account: mentor, isLeader: false });
    fireEvent.click(await screen.findByRole('button', { name: 'Record mentor check' }));
    fireEvent.change(screen.getByLabelText('Mentor remarks'), { target: { value: 'Review complete.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Record mentor check' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(await screen.findByText('Mentor check recorded.')).toBeTruthy();
    expect(milestoneApi.check).toHaveBeenCalledOnce();
    expect(onChanged).toHaveBeenCalledOnce();
  });

  it('keeps an uncertain action blocked if the server readback fails', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockRejectedValue(new Error('still offline'));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Starting work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    await waitFor(() => expect(milestoneApi.get).toHaveBeenCalledOnce());
    expect(screen.getAllByText('The result is unknown. Check the current server state before trying again.').length).toBeGreaterThan(0);
    expect(milestoneApi.action).toHaveBeenCalledOnce();
  });

  it('hides milestone data when uncertain action readback belongs to another project', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockResolvedValue(makeMilestone(31, { projectId: 99, status: 'IN_PROGRESS', version: 2 }));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Start work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(await screen.findByText('Milestones are unavailable for this account or project.')).toBeTruthy();
    expect(milestoneApi.action).toHaveBeenCalledOnce();
  });

  it('clears milestone data when the session expires during uncertain action readback', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockRejectedValue({ isAxiosError: true, response: { status: 401 } });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Start work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(await screen.findByText('Your session has expired. Sign in again to continue.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Start milestone' })).toBeNull();
  });

  it('checks the milestone list if the current milestone cannot be read after an uncertain action', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockRejectedValue({ isAxiosError: true, response: { status: 404 } });
    vi.mocked(milestoneApi.list)
      .mockResolvedValueOnce([makeMilestone(31)])
      .mockResolvedValueOnce([]);
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Start work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(await screen.findByRole('button', { name: 'I reviewed the current server state' })).toBeTruthy();
    expect(milestoneApi.action).toHaveBeenCalledOnce();
    expect(milestoneApi.list).toHaveBeenCalledTimes(2);
  });

  it('keeps an uncertain action available for review when readback finds a newer unrelated version', async () => {
    vi.mocked(milestoneApi.action).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockResolvedValue(
      makeMilestone(31, { status: 'NOT_STARTED', version: 3, title: 'Changed by another user' }),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Start work.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    fireEvent.click(await screen.findByRole('button', { name: 'I reviewed the current server state' }));
    expect((await screen.findAllByText('Current server version: 3')).length).toBeGreaterThan(0);
    expect(milestoneApi.action).toHaveBeenCalledOnce();
  });

  it('requires valid milestone fields before sending an update', async () => {
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    expect((await screen.findAllByText('This field is required.')).length).toBeGreaterThan(0);
    expect(milestoneApi.update).not.toHaveBeenCalled();
  });

  it('preserves an uncertain milestone update when another version exists on the server', async () => {
    vi.mocked(milestoneApi.update).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockResolvedValue(makeMilestone(31, { title: 'Different server title', version: 2 }));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'My unsent title' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Update the title.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(
      (await screen.findAllByText('The server has a newer version. Your draft was preserved; choose how to continue.')).length,
    ).toBeGreaterThan(0);
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('My unsent title');
    expect(milestoneApi.update).toHaveBeenCalledOnce();
  });

  it('confirms an uncertain update only when the new server values match the saved draft', async () => {
    vi.mocked(milestoneApi.update).mockRejectedValue(new Error('connection lost'));
    vi.mocked(milestoneApi.get).mockResolvedValue(makeMilestone(31, { title: 'Updated title', version: 2 }));
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Updated title' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Correct the title.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    await screen.findByText('The result is unknown. Check the current server state before trying again.');
    fireEvent.click(screen.getByRole('button', { name: 'Check current milestone' }));
    expect(await screen.findByText('Milestone saved.')).toBeTruthy();
    expect(milestoneApi.update).toHaveBeenCalledOnce();
    expect(onChanged).toHaveBeenCalledOnce();
  });

  it('keeps unsaved milestone changes when the user cancels the discard confirmation', async () => {
    vi.stubGlobal(
      'confirm',
      vi.fn(() => false),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Unfinished draft' } });
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Unfinished draft');
    expect(milestoneApi.update).not.toHaveBeenCalled();
  });

  it('discards the milestone draft only after explicit confirmation', async () => {
    vi.stubGlobal(
      'confirm',
      vi.fn(() => true),
    );
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Discard this draft' } });
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByLabelText('Title')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Edit milestone' }));
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Stage 31');
  });

  it('clears visible milestone data if the server denies an update', async () => {
    vi.mocked(milestoneApi.update).mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Revised title' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Fix title.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    expect(await screen.findByText('Milestones are unavailable for this account or project.')).toBeTruthy();
    expect(screen.queryByLabelText('Title')).toBeNull();
  });

  it('does not display an action response that belongs to a different project', async () => {
    vi.mocked(milestoneApi.action).mockResolvedValue(makeMilestone(31, { projectId: 99, status: 'IN_PROGRESS', version: 2 }));
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Starting now.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    expect(await screen.findByText('Milestones are unavailable for this account or project.')).toBeTruthy();
    expect(onChanged).not.toHaveBeenCalled();
  });
  it('selects the exact requested milestone from the project list', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([
      makeMilestone(31, { title: 'First stage' }),
      makeMilestone(32, { title: 'Requested stage' }),
    ]);
    setup({ milestoneIdQuery: '?milestoneId=32' });

    const requested = await screen.findByRole('heading', { level: 3, name: 'Requested stage' });

    expect(requested).toBeTruthy();
    expect(screen.getByRole('button', { name: /Requested stage/ }).getAttribute('aria-current')).toBe('step');
    expect(screen.getByRole('button', { name: /First stage/ }).getAttribute('aria-current')).toBeNull();
  });

  it('does not select an arbitrary milestone when a requested id is absent from the accessible list', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([makeMilestone(31, { title: 'First stage' })]);
    setup({ milestoneIdQuery: '?milestoneId=999' });

    expect((await screen.findByRole('alert')).textContent).toContain('Milestones are unavailable');
    expect(screen.getByRole('list', { name: 'Project milestones' })).toBeTruthy();
    expect(screen.getByRole('button', { name: /First stage/ }).getAttribute('aria-current')).toBeNull();
    expect(screen.queryByRole('heading', { level: 3, name: 'First stage' })).toBeNull();
  });

  it('treats malformed or duplicate milestone query ids as an unavailable target', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([makeMilestone(31, { title: 'First stage' })]);
    setup({ milestoneIdQuery: '?milestoneId=031&milestoneId=31' });

    expect((await screen.findByRole('alert')).textContent).toContain('Milestones are unavailable');
    expect(screen.getByRole('button', { name: /First stage/ }).getAttribute('aria-current')).toBeNull();
  });

  it('uses the complete server list order and displays API-backed status, dates, checks, and available activity', async () => {
    const first = makeMilestone(31, { title: 'Survey', deadline: '2026-10-20', status: 'IN_PROGRESS' });
    const second = makeMilestone(32, { title: 'Analysis', deadline: '2026-10-25', status: 'COMPLETED', overdue: false });
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([first, second]);
    setup();

    await screen.findByRole('button', { name: /Survey/ });
    expect(screen.getByText('Milestones: 2')).toBeTruthy();
    const timelineTitles = Array.from(
      screen.getByRole('list', { name: 'Project milestones' }).querySelectorAll('.cf-milestone-step-title'),
    ).map(item => item.textContent);
    expect(timelineTitles).toEqual(['Survey', 'Analysis']);
    expect(screen.getAllByText('In progress').length).toBeGreaterThan(0);
    expect(screen.getByText('Only the latest milestone details and mentor check are shown here.')).toBeTruthy();
    expect(screen.getByText('No mentor check is recorded.')).toBeTruthy();
    expect(screen.queryByText('Overdue')).toBeNull();
    expect(milestoneApi.list).toHaveBeenCalledWith(project.id, expect.any(AbortSignal));
  });

  it('limits leadership writes to student leaders in editable project states and mentor checks to the current mentor', () => {
    const completed = makeMilestone(31, { status: 'COMPLETED' });
    expect(canManageMilestones(project, 'STUDENT', true)).toBe(true);
    expect(canManageMilestones(project, 'ADMIN', true)).toBe(false);
    expect(canManageMilestones({ ...project, status: 'REVIEW' }, 'STUDENT', true)).toBe(false);
    expect(milestoneActionFor(project, 'STUDENT', true, makeMilestone(31))).toBe('start');
    expect(milestoneActionFor({ ...project, status: 'APPROVED' }, 'STUDENT', true, makeMilestone(31))).toBeUndefined();
    expect(canMentorCheck(project, 'MENTOR', mentor.id, completed)).toBe(true);
    expect(canMentorCheck(project, 'MENTOR', student.id, completed)).toBe(false);
    expect(canMentorCheck({ ...project, status: 'REVIEW' }, 'MENTOR', mentor.id, completed)).toBe(false);
    expect(canMentorCheck(project, 'ADMIN', mentor.id, completed)).toBe(false);
  });

  it('does not show a created milestone until the server responds', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([]);
    let resolveCreate!: (row: MilestoneDTO) => void;
    vi.mocked(milestoneApi.create).mockImplementation(
      () =>
        new Promise(resolve => {
          resolveCreate = resolve;
        }),
    );
    const { onChanged } = setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Add milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Field measurements' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Record the sample dimensions.' } });
    fireEvent.change(screen.getByLabelText('Deadline'), { target: { value: '2026-11-20' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));

    await waitFor(() =>
      expect(milestoneApi.create).toHaveBeenCalledWith({
        projectId: project.id,
        title: 'Field measurements',
        description: 'Record the sample dimensions.',
        deadline: '2026-11-20',
      }),
    );
    expect(screen.queryByRole('button', { name: /Field measurements/ })).toBeNull();
    expect(onChanged).not.toHaveBeenCalled();

    resolveCreate(makeMilestone(32, { title: 'Field measurements', deadline: '2026-11-20', description: 'Record the sample dimensions.' }));
    expect(await screen.findByRole('button', { name: /Field measurements/ })).toBeTruthy();
    expect(onChanged).toHaveBeenCalledOnce();
  });

  it('requires a reason for start and sends the server action with the current version', async () => {
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([makeMilestone(31)]);
    const { onChanged } = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Start milestone' }));
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    expect(await screen.findByText('Enter a reason to continue.')).toBeTruthy();
    expect(milestoneApi.action).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText('Reason for this status change'), { target: { value: 'Work has started.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Start milestone' }).at(-1)!);
    await waitFor(() => expect(milestoneApi.action).toHaveBeenCalledWith(31, 'start', { expectedVersion: 1, reason: 'Work has started.' }));
    expect((await screen.findAllByText('In progress')).length).toBeGreaterThan(0);
    expect(onChanged).toHaveBeenCalledOnce();
  });

  it('retains edit values through a 409 and only clears the prior check after a successful response', async () => {
    const checked = makeMilestone(31, {
      title: 'Survey',
      status: 'COMPLETED',
      checkedAt: '2026-10-13T07:00:00Z',
      checkedBy: { id: mentor.id, firstName: mentor.firstName, lastName: mentor.lastName },
      checkRemarks: 'Old remarks stay visible until the update succeeds.',
    });
    const conflictVersion = makeMilestone(31, { ...checked, title: 'Server title', version: 2 });
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([checked]);
    vi.mocked(milestoneApi.get).mockResolvedValueOnce(conflictVersion);
    const conflict = Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409, data: { fieldErrors: [] } } });
    vi.mocked(milestoneApi.update).mockRejectedValueOnce(conflict);
    let resolveUpdate!: (row: MilestoneDTO) => void;
    vi.mocked(milestoneApi.update).mockImplementationOnce(
      () =>
        new Promise(resolve => {
          resolveUpdate = resolve;
        }),
    );
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'My local title' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Updated after review.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    expect(await screen.findByText(/Your draft is still here/)).toBeTruthy();
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('My local title');
    expect(screen.getByText('Old remarks stay visible until the update succeeds.')).toBeTruthy();
    expect(screen.getByText('Current server version: 2')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Use server values' }));
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('Server title');
    expect(milestoneApi.update).toHaveBeenCalledTimes(1);

    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Server title revised' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Correcting the title.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    expect(screen.getByText('Old remarks stay visible until the update succeeds.')).toBeTruthy();
    resolveUpdate(makeMilestone(31, { title: 'Server title revised', status: 'COMPLETED', version: 3 }));
    expect(await screen.findByText('No mentor check is recorded.')).toBeTruthy();
    expect(screen.queryByText('Old remarks stay visible until the update succeeds.')).toBeNull();
  });

  it('compares the current milestone with the saved draft, rebases the draft, and retries with the persisted version', async () => {
    const initial = makeMilestone(31, { title: 'Original title', description: 'Original description', deadline: '2026-10-25' });
    const current = makeMilestone(31, {
      title: 'Current server title',
      description: 'Current server description',
      deadline: '2026-10-26',
      version: 2,
    });
    const conflict = Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409 } });
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([initial]);
    vi.mocked(milestoneApi.get).mockResolvedValueOnce(current);
    vi.mocked(milestoneApi.update)
      .mockRejectedValueOnce(conflict)
      .mockResolvedValueOnce(
        makeMilestone(31, {
          title: 'My local title',
          description: 'My local description',
          deadline: '2026-11-10',
          version: 3,
        }),
      );
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'My local title' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'My local description' } });
    fireEvent.change(screen.getByLabelText('Deadline'), { target: { value: '2026-11-10' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Keep the submitted wording.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));

    expect(await screen.findByText('Current server version: 2')).toBeTruthy();
    expect(screen.getAllByText('Current server title').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Current server description').length).toBeGreaterThan(0);
    const currentValues = screen.getByRole('region', { name: 'Current server values' });
    expect(currentValues.textContent).toContain('Current server title');
    expect(currentValues.textContent).toContain('Current server description');
    expect(currentValues.textContent).toContain('26 Oct 2026');
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('My local title');
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('My local description');

    fireEvent.click(screen.getByRole('button', { name: 'Keep my draft' }));
    expect(draftState.get(student.id, 'milestone-edit', '7:31')).toEqual({
      values: {
        title: 'My local title',
        description: 'My local description',
        deadline: '2026-11-10',
        reason: 'Keep the submitted wording.',
      },
      expectedVersion: 2,
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));

    await waitFor(() =>
      expect(milestoneApi.update).toHaveBeenLastCalledWith(31, {
        title: 'My local title',
        description: 'My local description',
        deadline: '2026-11-10',
        reason: 'Keep the submitted wording.',
        expectedVersion: 2,
      }),
    );
    expect(await screen.findByText('Milestone saved.')).toBeTruthy();
  });

  it('retries reading the current milestone after a temporary read failure without repeating the update', async () => {
    const initial = makeMilestone(31, { title: 'Original title' });
    const current = makeMilestone(31, { title: 'Current server title', version: 2 });
    const conflict = Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409 } });
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([initial]);
    vi.mocked(milestoneApi.get).mockRejectedValueOnce(new Error('temporary read failure')).mockResolvedValueOnce(current);
    vi.mocked(milestoneApi.update).mockRejectedValueOnce(conflict);
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Edit milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'My local title' } });
    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Keep the local title.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));

    expect(await screen.findByText('Milestones could not be loaded.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }));
    const currentValues = await screen.findByRole('region', { name: 'Current server values' });
    expect(currentValues.textContent).toContain('Current server title');
    expect((screen.getByLabelText('Title') as HTMLInputElement).value).toBe('My local title');
    expect(milestoneApi.update).toHaveBeenCalledOnce();
  });

  it('reconciles an unknown create through an unfiltered list and never matches by title', async () => {
    vi.mocked(milestoneApi.list)
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([makeMilestone(32, { title: 'Possible duplicate', deadline: '2026-11-20' })]);
    vi.mocked(milestoneApi.create).mockRejectedValueOnce(new Error('network outcome unknown'));
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Add milestone' }));
    fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Possible duplicate' } });
    fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Check the saved result.' } });
    fireEvent.change(screen.getByLabelText('Deadline'), { target: { value: '2026-11-20' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save milestone' }));
    expect(await screen.findByText(/The create result is unknown/)).toBeTruthy();
    expect(milestoneApi.create).toHaveBeenCalledOnce();

    fireEvent.click(screen.getByRole('button', { name: 'Refresh the milestone list' }));
    expect(await screen.findByText(/Review the refreshed full milestone list/)).toBeTruthy();
    expect(await screen.findByRole('button', { name: /Possible duplicate/ })).toBeTruthy();
    expect(screen.queryByText('Milestone added.')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'I reviewed the current server state' }));
    expect(screen.queryByText(/The create result is unknown/)).toBeNull();
    expect(milestoneApi.create).toHaveBeenCalledOnce();
  });

  it('lets only the current mentor record a separate check and keeps the milestone status unchanged', async () => {
    const completed = makeMilestone(31, { status: 'COMPLETED', completedAt: '2026-10-13T06:00:00Z' });
    const checked = makeMilestone(31, {
      ...completed,
      version: 2,
      checkedAt: '2026-10-13T07:00:00Z',
      checkedBy: { id: mentor.id, firstName: mentor.firstName, lastName: mentor.lastName },
      checkRemarks: 'Measurements match.',
    });
    vi.mocked(milestoneApi.list).mockResolvedValueOnce([completed]);
    vi.mocked(milestoneApi.check).mockResolvedValueOnce(checked);
    setup({ account: mentor, isLeader: false });

    fireEvent.click(await screen.findByRole('button', { name: 'Record mentor check' }));
    fireEvent.change(screen.getByLabelText('Mentor remarks'), { target: { value: 'Measurements match.' } });
    fireEvent.click(screen.getAllByRole('button', { name: 'Record mentor check' }).at(-1)!);
    await waitFor(() => expect(milestoneApi.check).toHaveBeenCalledWith(31, { expectedVersion: 1, remarks: 'Measurements match.' }));
    expect(await screen.findByText('Measurements match.')).toBeTruthy();
    expect(screen.getAllByText('Completed').length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: 'Start milestone' })).toBeNull();
  });
});
