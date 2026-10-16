import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, ProjectDTO, ProjectMemberDTO, SubmissionMemberDTO, TeamMemberDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { teamApi } from '../teams/team-api';
import { projectApi } from './project-api';
import { ProjectMembers } from './project-members';

const memberAccount: AccountDTO = {
  id: 12,
  firstName: 'Casey',
  lastName: 'Student',
  email: 'casey@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const leaderAccount: AccountDTO = {
  ...memberAccount,
  id: 11,
  firstName: 'Alex',
  lastName: 'Leader',
  email: 'alex@example.test',
};
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Project',
  description: 'Description',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-10-20',
  createdByUserId: 11,
  problemFlag: false,
  submissionNumber: 1,
  version: 5,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const currentMember: ProjectMemberDTO = {
  id: 41,
  projectId: 7,
  user: { id: 12, firstName: 'Casey', lastName: 'Student' },
  joinedAt: '2026-10-12T08:00:00Z',
  version: 1,
};
const roster: TeamMemberDTO[] = [
  {
    id: 31,
    teamId: 3,
    user: { id: 11, firstName: 'Alex', lastName: 'Leader' },
    role: 'LEADER',
    joinedAt: '2026-10-10T08:00:00Z',
    version: 1,
  },
  { id: 32, teamId: 3, user: currentMember.user, role: 'MEMBER', joinedAt: '2026-10-11T08:00:00Z', version: 1 },
];

const setup = (options: { selectedProject?: ProjectDTO; account?: AccountDTO; isLeader?: boolean; members?: ProjectMemberDTO[] } = {}) => {
  const currentAccount = options.account ?? memberAccount;
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: currentAccount, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
    },
  });
  const onChanged = vi.fn();
  const view = render(
    <Provider store={store}>
      <ProjectMembers
        project={options.selectedProject ?? project}
        isLeader={options.isLeader ?? false}
        teamMembers={roster}
        rosterState="ready"
        onChanged={onChanged}
      />
    </Provider>,
  );
  return { ...view, onChanged };
};

afterEach(() => vi.restoreAllMocks());

describe('project membership lifecycle UI', () => {
  it('requires explicit confirmation before a member leaves and refreshes access after the DELETE succeeds', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockResolvedValue();
    vi.spyOn(projectApi, 'members').mockResolvedValueOnce([currentMember]).mockResolvedValueOnce([]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    const { onChanged } = setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave project' }));
    expect(remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    await waitFor(() => expect(remove).toHaveBeenCalledWith(7, 12, 5));
    expect(await screen.findByText('You left the project. Current project access has ended.')).toBeTruthy();
    expect(onChanged).toHaveBeenCalled();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('shows the task blocker returned by the server and does not report a successful exit', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'membership.assignedTasks' } },
    });
    vi.spyOn(projectApi, 'members').mockResolvedValue([currentMember]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    expect(await screen.findByText(/unfinished TODO, IN_PROGRESS, or REVIEW tasks/i)).toBeTruthy();
    expect(screen.getAllByText('Casey Student').length).toBeGreaterThan(0);
    expect(remove).toHaveBeenCalledOnce();
  });

  it('lets the current team leader remove a project member after explicit confirmation', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockResolvedValue();
    vi.spyOn(projectApi, 'members').mockResolvedValueOnce([currentMember]).mockResolvedValueOnce([]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    const { onChanged } = setup({ account: leaderAccount, isLeader: true });

    fireEvent.click(await screen.findByRole('button', { name: 'Remove from project' }));
    expect(remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    await waitFor(() => expect(remove).toHaveBeenCalledWith(7, 12, 5));
    expect(await screen.findByText('Project member removed.')).toBeTruthy();
    expect(onChanged).toHaveBeenCalled();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('does not allow direct membership changes on a completed project', async () => {
    vi.spyOn(projectApi, 'members').mockResolvedValue([currentMember]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    setup({ selectedProject: { ...project, status: 'COMPLETED' } });

    expect(await screen.findByText('This completed project is read-only. Historical membership cannot be changed here.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Leave project' })).toBeNull();
  });

  it('does not offer membership changes while a project is submitted or under review', async () => {
    vi.spyOn(projectApi, 'members').mockResolvedValue([currentMember]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    setup({ selectedProject: { ...project, status: 'REVIEW' } });

    expect(await screen.findByText(/submitted or under review/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Leave project' })).toBeNull();
  });

  it('reads back an unknown result before allowing another membership request', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockRejectedValue(new Error('response lost'));
    vi.spyOn(projectApi, 'members').mockResolvedValueOnce([currentMember]).mockResolvedValueOnce([currentMember]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, version: 6 });
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));
    expect(remove).toHaveBeenCalledOnce();
    expect(await screen.findByText(/current membership is unchanged/i)).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('clears protected project membership and history after an accepted self-exit with a lost response', async () => {
    const history: SubmissionMemberDTO[] = [{ submissionNumber: 1, user: currentMember.user, wasLeader: false }];
    const remove = vi.spyOn(projectApi, 'removeMember').mockRejectedValue(new Error('response lost'));
    vi.spyOn(projectApi, 'members').mockResolvedValueOnce([currentMember]).mockResolvedValueOnce([]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue(history);
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, version: 6 });
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    const { onChanged } = setup();

    expect(await screen.findByText('Submission history members')).toBeTruthy();
    fireEvent.click(await screen.findByRole('button', { name: 'Leave project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    expect(await screen.findByText('You left the project. Current project access has ended.')).toBeTruthy();
    expect(screen.queryByText('Casey Student')).toBeNull();
    expect(screen.queryByText('Submission history members')).toBeNull();
    expect(onChanged).toHaveBeenCalledOnce();
    expect(remove).toHaveBeenCalledOnce();
  });

  it('requires an explicit readback after a version conflict and never repeats the DELETE', async () => {
    const remove = vi.spyOn(projectApi, 'removeMember').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'version.conflict' } },
    });
    vi.spyOn(projectApi, 'members').mockResolvedValue([currentMember]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, version: 6 });
    vi.spyOn(teamApi, 'members').mockResolvedValue(roster);
    setup();

    fireEvent.click(await screen.findByRole('button', { name: 'Leave project' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm membership change' }));

    fireEvent.click(await screen.findByRole('button', { name: 'Check current project membership' }));
    expect(await screen.findByText(/current membership is unchanged/i)).toBeTruthy();
    expect(remove).toHaveBeenCalledOnce();
    expect(projectApi.detail).toHaveBeenCalled();
  });
});
