import React from 'react';
import axios from 'axios';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { Storage } from 'react-jhipster';
import { Link, MemoryRouter, Route, Routes, useSearchParams } from 'react-router';
import type {
  AccountDTO,
  CategoryDTO,
  MilestoneDTO,
  PageTaskDTO,
  ProjectDTO,
  ProjectMemberDTO,
  ProjectSummaryDTO,
  SubmissionMemberDTO,
  TaskDTO,
  TeamDTO,
  TeamMemberDTO,
} from 'app/shared/api/campusflow';
import authentication, { accountUpdated, getAuthSessionEpoch, initialState } from 'app/shared/reducers/authentication';
import { advanceAuthSessionEpoch } from 'app/shared/reducers/auth-session';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';
import locale from 'app/shared/reducers/locale';
import { updateLocale } from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { teamApi } from '../teams/team-api';
import { taskApi } from '../tasks/task-api';
import { projectApi } from './project-api';
import { ProjectForm } from './project-form';
import { ProjectList } from './project-list';
import { ProjectWorkspace } from './project-workspace';
import { attachmentApi } from '../attachments/attachment-api';
import { discussionApi } from '../discussion/discussion-api';
import { milestoneApi } from '../milestones/milestone-api';
import { assistantApi } from '../assistant/assistant-api';

const account: AccountDTO = {
  id: 11,
  firstName: 'A',
  lastName: 'B',
  email: 'a@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const team: TeamDTO = {
  id: 3,
  name: 'Math',
  description: 'Research',
  leaderId: 11,
  memberCount: 2,
  version: 1,
  createdAt: '2026-10-10T08:00:00Z',
};
const category: CategoryDTO = { id: 4, nameKk: 'Ғылым', nameRu: 'Наука', nameEn: 'Science', active: true, version: 1 };
const summary: ProjectSummaryDTO = {
  id: 7,
  teamId: 3,
  teamName: 'Math',
  categoryId: 4,
  title: 'Real project',
  status: 'DRAFT',
  deadline: '2026-10-20',
  progressPercent: 0,
  version: 1,
};
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Real project',
  description: 'Study',
  status: 'DRAFT',
  startDate: '2026-10-12',
  deadline: '2026-10-20',
  createdByUserId: 11,
  problemFlag: false,
  submissionNumber: 0,
  version: 1,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const leaderRoster: TeamMemberDTO[] = [
  { id: 31, teamId: 3, user: { id: 11, firstName: 'A', lastName: 'B' }, role: 'LEADER', joinedAt: '2026-10-10T08:00:00Z', version: 1 },
  { id: 32, teamId: 3, user: { id: 12, firstName: 'C', lastName: 'D' }, role: 'MEMBER', joinedAt: '2026-10-11T08:00:00Z', version: 1 },
  { id: 33, teamId: 3, user: { id: 14, firstName: 'E', lastName: 'F' }, role: 'MEMBER', joinedAt: '2026-10-12T08:00:00Z', version: 1 },
];
const projectMember: ProjectMemberDTO = {
  id: 41,
  projectId: 7,
  user: { id: 12, firstName: 'C', lastName: 'D' },
  joinedAt: '2026-10-12T08:00:00Z',
  version: 1,
};
const submissionHistory: SubmissionMemberDTO[] = [
  { submissionNumber: 1, user: { id: 15, firstName: 'G', lastName: 'H' }, wasLeader: true },
];

const ProjectSearchProbe = () => {
  const [params] = useSearchParams();
  return <output data-testid="project-search-params">{params.toString()}</output>;
};

const setup = (
  path: string,
  role: AccountDTO['role'] = 'STUDENT',
  currentLocale: 'kk' | 'ru' | 'en' = 'en',
  withSwitch = false,
  withSearchProbe = false,
) => {
  const currentAccount = { ...account, role };
  draftState.activate(currentAccount.id);
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: currentAccount, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale, loadedKeys: [currentLocale], lastChange: 0 },
    },
  });
  const view = render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        {withSwitch && <Link to="/projects/8/overview">Switch project</Link>}
        {withSearchProbe && <ProjectSearchProbe />}
        <Routes>
          <Route path="/projects" element={<ProjectList />} />
          <Route path="/projects/new" element={<ProjectForm />} />
          <Route path="/projects/:id/edit" element={<ProjectForm />} />
          <Route path="/projects/:id" element={<ProjectWorkspace />} />
          <Route path="/projects/:id/:tab" element={<ProjectWorkspace />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
  return { ...view, store };
};

const fillNewProject = async (expectEnabled = true) => {
  fireEvent.change(await screen.findByLabelText('Project title'), { target: { value: 'Real project' } });
  fireEvent.change(screen.getByLabelText('Description'), { target: { value: 'Study' } });
  fireEvent.change(screen.getByLabelText('Start date'), { target: { value: '2026-10-12' } });
  fireEvent.change(screen.getByLabelText('Deadline'), { target: { value: '2026-10-20' } });
  fireEvent.change(screen.getByLabelText('Project team'), { target: { value: '3' } });
  fireEvent.change(screen.getByLabelText('Category'), { target: { value: '4' } });
  if (expectEnabled) {
    await waitFor(() => expect((screen.getByRole('button', { name: 'Create project' }) as HTMLButtonElement).disabled).toBe(false));
  }
};

beforeEach(() => {
  vi.spyOn(axios, 'get').mockResolvedValue({ data: account } as never);
  vi.spyOn(projectApi, 'list').mockResolvedValue({ content: [summary], page: 0, size: 20, totalElements: 1, totalPages: 1 });
  vi.spyOn(projectApi, 'detail').mockResolvedValue(project);
  vi.spyOn(projectApi, 'summary').mockResolvedValue(summary);
  vi.spyOn(projectApi, 'members').mockResolvedValue([]);
  vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue([]);
  vi.spyOn(projectApi, 'readiness').mockResolvedValue({ taskCount: 0, allTasksDone: true, allMilestonesCompleted: true });
  vi.spyOn(projectApi, 'categories').mockResolvedValue([category]);
  vi.spyOn(teamApi, 'myTeams').mockResolvedValue([team]);
  vi.spyOn(teamApi, 'detail').mockResolvedValue(team);
  vi.spyOn(teamApi, 'members').mockResolvedValue(leaderRoster);
  vi.spyOn(taskApi, 'list').mockResolvedValue({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  vi.spyOn(milestoneApi, 'list').mockResolvedValue([]);
  vi.spyOn(attachmentApi, 'list').mockResolvedValue([]);
  vi.spyOn(discussionApi, 'comments').mockResolvedValue([]);
  vi.spyOn(discussionApi, 'feedback').mockResolvedValue([]);
  vi.spyOn(discussionApi, 'project').mockResolvedValue(project);
});
afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
  Storage.session.remove(AUTHENTICATION_TOKEN_KEY);
  advanceAuthSessionEpoch();
});

describe('student project pages', () => {
  it.each([
    ['en', 'Participants: 1'],
    ['ru', 'Участники: 1'],
    ['kk', 'Қатысушылар: 1'],
  ] as const)('labels the real participant count without inflection in %s', async (selectedLocale, label) => {
    setup('/projects/7/overview', 'STUDENT', selectedLocale);
    expect(await screen.findByText(label)).toBeTruthy();
  });
  it.each([
    ['en', ['Not started', 'In progress', 'Completed']],
    ['ru', ['Не начат', 'В работе', 'Завершён']],
    ['kk', ['Басталмаған', 'Орындалуда', 'Аяқталған']],
  ] as const)('shows and names every milestone status in %s', async (selectedLocale, labels) => {
    vi.spyOn(milestoneApi, 'list').mockResolvedValue(
      (['NOT_STARTED', 'IN_PROGRESS', 'COMPLETED'] as const).map((status, index) => ({
        id: 31 + index,
        projectId: 7,
        title: `Stage ${index + 1}`,
        description: '',
        deadline: `2026-10-${18 + index}`,
        status,
        overdue: false,
        version: 1,
        createdAt: '2026-10-12T08:00:00Z',
        updatedAt: '2026-10-12T08:00:00Z',
      })),
    );
    setup('/projects/7/overview', 'STUDENT', selectedLocale);

    for (const [index, label] of labels.entries()) {
      const stage = await screen.findByRole('link', { name: `Stage ${index + 1} — ${label} — ${index + 1}` });
      expect(stage.textContent).toContain(label);
    }
  });
  it('shows nearest active tasks even when completed tasks fill the first server page', async () => {
    const base: TaskDTO = {
      id: 80,
      projectId: 7,
      title: 'Old completed',
      description: '',
      assignee: { id: 12, firstName: 'C', lastName: 'D' },
      status: 'DONE',
      priority: 'LOW',
      deadline: '2026-10-15',
      createdByUserId: 11,
      overdue: false,
      version: 1,
      createdAt: '2026-10-12T08:00:00Z',
      updatedAt: '2026-10-12T08:00:00Z',
    };
    const active = [
      { ...base, id: 83, title: 'Review later', status: 'REVIEW' as const, deadline: '2026-10-20' },
      { ...base, id: 82, title: 'Start now', status: 'TODO' as const, deadline: '2026-10-19' },
      { ...base, id: 81, title: 'Continue now', status: 'IN_PROGRESS' as const, deadline: '2026-10-19' },
    ];
    vi.spyOn(taskApi, 'list').mockImplementation((_id, _page, filters, _signal, _sort, size) => {
      const rows =
        filters.status === 'DONE'
          ? [base]
          : filters.status
            ? active.filter(task => task.status === filters.status)
            : [base, { ...base, id: 79 }, { ...base, id: 78 }];
      return Promise.resolve({
        content: rows.slice(0, size),
        page: 0,
        size: size ?? 3,
        totalElements: filters.status === 'DONE' ? 24 : filters.status ? rows.length : 27,
        totalPages: 9,
      });
    });
    setup('/projects/7/overview');

    expect(await screen.findByText('Start now')).toBeTruthy();
    const links = screen.getAllByRole('link', { name: /Start now|Continue now|Review later/ });
    expect(links.map(link => link.textContent)).toEqual(['Continue now', 'Start now', 'Review later']);
    expect(screen.queryByText('Old completed')).toBeNull();
    expect(screen.getByText('24 of 27')).toBeTruthy();
    expect(taskApi.list).toHaveBeenCalledWith(7, 0, { status: 'IN_PROGRESS' }, expect.any(AbortSignal), 'deadline,asc', 3);
  });
  it.each([
    ['en', 'No upcoming tasks.'],
    ['ru', 'Нет предстоящих задач.'],
    ['kk', 'Алдағы тапсырмалар жоқ.'],
  ] as const)('shows an honest all-complete empty state in %s', async (selectedLocale, emptyLabel) => {
    const completed: TaskDTO = {
      id: 90,
      projectId: 7,
      title: 'Finished work',
      description: '',
      assignee: { id: 12, firstName: 'C', lastName: 'D' },
      status: 'DONE',
      priority: 'LOW',
      deadline: '2026-10-18',
      createdByUserId: 11,
      overdue: false,
      version: 1,
      createdAt: '2026-10-12T08:00:00Z',
      updatedAt: '2026-10-12T08:00:00Z',
    };
    vi.spyOn(taskApi, 'list').mockImplementation((_id, _page, filters, _signal, _sort, size) =>
      Promise.resolve({
        content: filters.status && filters.status !== 'DONE' ? [] : [completed],
        page: 0,
        size: size ?? 3,
        totalElements: filters.status && filters.status !== 'DONE' ? 0 : 12,
        totalPages: 12,
      }),
    );
    setup('/projects/7/overview', 'STUDENT', selectedLocale);

    expect(await screen.findByText(emptyLabel)).toBeTruthy();
    expect(screen.queryByText('Finished work')).toBeNull();
  });
  it('aborts overview reads and hides old project data after a project switch', async () => {
    let releaseTasks!: (page: PageTaskDTO) => void;
    let releaseMilestones!: (rows: MilestoneDTO[]) => void;
    const pendingTasks = new Promise<PageTaskDTO>(resolve => {
      releaseTasks = resolve;
    });
    const pendingMilestones = new Promise<MilestoneDTO[]>(resolve => {
      releaseMilestones = resolve;
    });
    const oldTask: TaskDTO = {
      id: 81,
      projectId: 7,
      title: 'Private old task',
      description: '',
      assignee: { id: 12, firstName: 'C', lastName: 'D' },
      status: 'TODO',
      priority: 'LOW',
      deadline: '2026-10-18',
      createdByUserId: 11,
      overdue: false,
      version: 1,
      createdAt: '2026-10-12T08:00:00Z',
      updatedAt: '2026-10-12T08:00:00Z',
    };
    vi.spyOn(projectApi, 'detail').mockImplementation(id =>
      Promise.resolve(id === 8 ? { ...project, id: 8, title: 'Project eight' } : project),
    );
    vi.spyOn(projectApi, 'summary').mockImplementation(id =>
      Promise.resolve(id === 8 ? { ...summary, id: 8, title: 'Project eight' } : summary),
    );
    vi.spyOn(taskApi, 'list').mockImplementation(id =>
      id === 7 ? pendingTasks : Promise.resolve({ content: [], page: 0, size: 3, totalElements: 0, totalPages: 0 }),
    );
    vi.spyOn(milestoneApi, 'list').mockImplementation(id => (id === 7 ? pendingMilestones : Promise.resolve([])));
    setup('/projects/7/overview', 'STUDENT', 'en', true);
    await waitFor(() => expect(taskApi.list).toHaveBeenCalledWith(7, 0, {}, expect.any(AbortSignal), 'deadline,asc', 1));

    fireEvent.click(screen.getByRole('link', { name: 'Switch project' }));
    expect(await screen.findByRole('heading', { name: 'Project eight' })).toBeTruthy();
    await act(async () => {
      releaseTasks({ content: [oldTask], page: 0, size: 3, totalElements: 1, totalPages: 1 });
      releaseMilestones([
        {
          id: 31,
          projectId: 7,
          title: 'Private old stage',
          description: '',
          deadline: '2026-10-18',
          status: 'NOT_STARTED',
          overdue: false,
          version: 1,
          createdAt: '2026-10-12T08:00:00Z',
          updatedAt: '2026-10-12T08:00:00Z',
        },
      ]);
      await Promise.resolve();
    });
    expect(screen.queryByText('Private old task')).toBeNull();
    expect(screen.queryByText('Private old stage')).toBeNull();
    const oldSignal = vi.mocked(taskApi.list).mock.calls.find(call => call[0] === 7)?.[3];
    expect(oldSignal?.aborted).toBe(true);
  });
  it('uses real task and milestone records in the project overview', async () => {
    const task: TaskDTO = {
      id: 81,
      projectId: 7,
      title: 'Map the library',
      description: 'Field work',
      assignee: { id: 12, firstName: 'C', lastName: 'D' },
      status: 'IN_PROGRESS',
      priority: 'MEDIUM',
      deadline: '2026-10-19',
      createdByUserId: 11,
      overdue: false,
      version: 1,
      createdAt: '2026-10-12T08:00:00Z',
      updatedAt: '2026-10-12T08:00:00Z',
    };
    vi.spyOn(taskApi, 'list').mockImplementation((_projectId, _page, filters) =>
      Promise.resolve({
        content: filters.status && filters.status !== task.status ? [] : [task],
        page: 0,
        size: 3,
        totalElements: filters.status && filters.status !== task.status ? 0 : 1,
        totalPages: 1,
      }),
    );
    vi.spyOn(milestoneApi, 'list').mockResolvedValue([
      {
        id: 31,
        projectId: 7,
        title: 'Prototype',
        description: 'Build',
        deadline: '2026-10-18',
        status: 'IN_PROGRESS',
        overdue: false,
        version: 1,
        createdAt: '2026-10-12T08:00:00Z',
        updatedAt: '2026-10-12T08:00:00Z',
      },
    ]);
    vi.spyOn(projectApi, 'members').mockResolvedValue([projectMember]);
    setup('/projects/7/overview');

    expect(await screen.findByText('Prototype')).toBeTruthy();
    expect(screen.getByText('Map the library')).toBeTruthy();
    expect(screen.getAllByText('0 of 1')).toHaveLength(2);
    expect(screen.getByLabelText('C D')).toBeTruthy();
    expect(screen.queryByLabelText('E F')).toBeNull();
    expect(screen.getByRole('link', { name: 'All tasks' }).getAttribute('href')).toBe('/projects/7/tasks');
  });

  it('shows a read error rather than zero counts when overview data fails', async () => {
    vi.spyOn(taskApi, 'list').mockRejectedValue(new Error('network down'));
    vi.spyOn(milestoneApi, 'list').mockRejectedValue(new Error('network down'));
    setup('/projects/7/overview');

    expect((await screen.findAllByText('Tasks could not be loaded.')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('Milestones could not be loaded.').length).toBeGreaterThan(0);
    expect(screen.queryByText('0 of 0')).toBeNull();
    vi.mocked(taskApi.list).mockResolvedValue({ content: [], page: 0, size: 3, totalElements: 0, totalPages: 0 });
    vi.mocked(milestoneApi.list).mockResolvedValue([]);
    fireEvent.click(screen.getAllByRole('button', { name: 'Try again' })[0]);
    await waitFor(() => expect(screen.getAllByText('0 of 0')).toHaveLength(2));
  });
  it('passes the milestone deep-link id through the project workspace to the selected timeline stage', async () => {
    const milestones: MilestoneDTO[] = [
      {
        id: 31,
        projectId: project.id,
        title: 'First stage',
        description: 'First recorded stage.',
        deadline: '2026-10-18',
        status: 'NOT_STARTED',
        overdue: false,
        version: 1,
        createdAt: '2026-10-12T08:00:00Z',
        updatedAt: '2026-10-12T08:00:00Z',
      },
      {
        id: 32,
        projectId: project.id,
        title: 'Requested stage',
        description: 'Requested recorded stage.',
        deadline: '2026-10-19',
        status: 'NOT_STARTED',
        overdue: false,
        version: 1,
        createdAt: '2026-10-12T08:00:00Z',
        updatedAt: '2026-10-12T08:00:00Z',
      },
    ];
    vi.spyOn(milestoneApi, 'list').mockResolvedValue(milestones);
    setup('/projects/7/milestones?milestoneId=32');

    expect(await screen.findByRole('heading', { level: 3, name: 'Requested stage' })).toBeTruthy();
    expect(screen.getByRole('button', { name: /Requested stage/ }).getAttribute('aria-current')).toBe('step');
    expect(screen.getByRole('button', { name: /First stage/ }).getAttribute('aria-current')).toBeNull();
  });

  it('renders project list deadlines as numeric kk dates', async () => {
    setup('/projects', 'STUDENT', 'kk');

    expect(await screen.findByText('20.10.2026')).toBeTruthy();
    expect(screen.queryByText('2026 M10 20')).toBeNull();
  });

  it('allows the team leader to confirm deletion from the project workspace', async () => {
    vi.spyOn(projectApi, 'remove').mockResolvedValue(undefined);
    vi.mocked(projectApi.list).mockResolvedValue({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    setup('/projects/7/overview');

    fireEvent.click(await screen.findByRole('button', { name: 'Delete project' }));
    expect(projectApi.remove).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Confirm project deletion' }));

    expect(await screen.findByRole('heading', { name: 'Projects', level: 1 })).toBeTruthy();
    expect(projectApi.remove).toHaveBeenCalledOnce();
    expect(projectApi.remove).toHaveBeenCalledWith(project.id, project.version, undefined);
  });

  it('uses the scoped server page and resets paging when a search changes', async () => {
    setup('/projects');
    expect(await screen.findByText('Real project')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Search my projects'), { target: { value: 'Study' } });
    fireEvent.click(screen.getByRole('button', { name: 'Search' }));
    await waitFor(() =>
      expect(projectApi.list).toHaveBeenLastCalledWith(0, expect.objectContaining({ search: 'Study' }), expect.any(AbortSignal)),
    );
  });

  it('returns a stale project URL to the last available page and keeps the filters', async () => {
    const list = vi.mocked(projectApi.list).mockImplementation(requestedPage =>
      Promise.resolve({
        content: requestedPage === 1 ? [{ ...summary, title: 'Remaining project' }] : [],
        page: requestedPage,
        size: 20,
        totalElements: 21,
        totalPages: 2,
      }),
    );
    setup('/projects?page=3&search=Study&status=DRAFT', 'STUDENT', 'en', false, true);

    expect(await screen.findByText('Remaining project')).toBeTruthy();
    expect(list).toHaveBeenCalledWith(3, expect.objectContaining({ search: 'Study', status: 'DRAFT' }), expect.any(AbortSignal));
    expect(list).toHaveBeenCalledWith(1, expect.objectContaining({ search: 'Study', status: 'DRAFT' }), expect.any(AbortSignal));
    const params = new URLSearchParams(screen.getByTestId('project-search-params').textContent || '');
    expect(params.get('page')).toBe('1');
    expect(params.get('search')).toBe('Study');
    expect(params.get('status')).toBe('DRAFT');
    expect(screen.getByText('Page 2 of 2')).toBeTruthy();
  });

  it('removes a stale page parameter when no matching projects remain', async () => {
    const list = vi
      .mocked(projectApi.list)
      .mockImplementation(requestedPage =>
        Promise.resolve({ content: [], page: requestedPage, size: 20, totalElements: 0, totalPages: 0 }),
      );
    setup('/projects?page=2&search=Study', 'STUDENT', 'en', false, true);

    expect(await screen.findByText('No projects match these search terms and filters.')).toBeTruthy();
    expect(list).toHaveBeenCalledWith(2, expect.objectContaining({ search: 'Study' }), expect.any(AbortSignal));
    expect(list).toHaveBeenCalledWith(0, expect.objectContaining({ search: 'Study' }), expect.any(AbortSignal));
    const params = new URLSearchParams(screen.getByTestId('project-search-params').textContent || '');
    expect(params.has('page')).toBe(false);
    expect(params.get('search')).toBe('Study');
  });

  it('lets only the fresh leader of an open team create a project', async () => {
    const create = vi.spyOn(projectApi, 'create').mockResolvedValue(project);
    setup('/projects/new');
    await fillNewProject();
    fireEvent.click(screen.getByRole('button', { name: 'Create project' }));
    await waitFor(() =>
      expect(create).toHaveBeenCalledWith({
        title: 'Real project',
        description: 'Study',
        teamId: 3,
        categoryId: 4,
        startDate: '2026-10-12',
        deadline: '2026-10-20',
      }),
    );
    expect(await screen.findByRole('heading', { name: 'Real project' })).toBeTruthy();
  });

  it('does not create when the selected team detail no longer identifies this account as leader', async () => {
    vi.spyOn(teamApi, 'detail').mockResolvedValue({ ...team, leaderId: 99 });
    const create = vi.spyOn(projectApi, 'create');
    setup('/projects/new');
    await fillNewProject(false);
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.getAllByText(/selected team is no longer available/i).length).toBeGreaterThan(0);
    expect((screen.getByRole('button', { name: 'Create project' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Create project' }));
    expect(create).not.toHaveBeenCalled();
  });

  it('compares every current editable project value with the saved draft before an explicit keep-and-retry', async () => {
    const nextCategory: CategoryDTO = { id: 5, nameKk: 'Биология', nameRu: 'Биология', nameEn: 'Biology', active: true, version: 1 };
    const current = {
      ...project,
      title: 'Server title',
      description: 'Current description from another editor.',
      categoryId: nextCategory.id,
      startDate: '2026-10-13',
      deadline: '2026-10-29',
      version: 2,
    };
    const update = vi
      .spyOn(projectApi, 'update')
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } })
      .mockResolvedValue({ ...current, description: 'My local description', version: 3 });
    vi.spyOn(projectApi, 'categories').mockResolvedValue([category, nextCategory]);
    vi.spyOn(projectApi, 'detail').mockResolvedValueOnce(project).mockResolvedValueOnce(current);
    setup('/projects/7/edit');
    fireEvent.change(await screen.findByLabelText('Description'), { target: { value: 'My local description' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));
    await waitFor(() =>
      expect(update).toHaveBeenCalledWith(7, expect.objectContaining({ description: 'My local description', expectedVersion: 1 })),
    );

    const currentValues = screen.getByRole('region', { name: 'Current project version loaded from the server.' });
    expect(currentValues.textContent).toContain('Server title');
    expect(currentValues.textContent).toContain('Current description from another editor.');
    expect(currentValues.textContent).toContain('Biology');
    expect(currentValues.textContent).toContain('13 Oct 2026');
    expect(currentValues.textContent).toContain('29 Oct 2026');
    expect((screen.getByLabelText('Project title') as HTMLInputElement).value).toBe('Real project');
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('My local description');
    expect((screen.getByLabelText('Category') as HTMLSelectElement).value).toBe('4');
    expect((screen.getByLabelText('Start date') as HTMLInputElement).value).toBe('2026-10-12');
    expect((screen.getByLabelText('Deadline') as HTMLInputElement).value).toBe('2026-10-20');
    expect(screen.getByRole('button', { name: 'Use current values' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Keep my changes' })).toBeTruthy();

    fireEvent.click(await screen.findByRole('button', { name: 'Keep my changes' }));
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('My local description');
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));
    await waitFor(() =>
      expect(update).toHaveBeenLastCalledWith(7, {
        title: 'Real project',
        description: 'My local description',
        categoryId: 4,
        startDate: '2026-10-12',
        deadline: '2026-10-20',
        expectedVersion: 2,
      }),
    );
    expect(await screen.findByRole('heading', { name: 'Real project' })).toBeTruthy();
  });

  it('keeps the saved base version across a locale reload and compares again after the stale retry conflicts', async () => {
    const firstCurrent = { ...project, title: 'Server title v2', description: 'Server description v2', version: 2 };
    const localeCurrent = { ...project, title: 'Server title v3', description: 'Server description v3', version: 3 };
    const update = vi
      .spyOn(projectApi, 'update')
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } })
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } })
      .mockResolvedValue({ ...localeCurrent, description: 'My local description', version: 4 });
    const detail = vi
      .spyOn(projectApi, 'detail')
      .mockResolvedValueOnce(project)
      .mockResolvedValueOnce(firstCurrent)
      .mockResolvedValue(localeCurrent);
    const { store } = setup('/projects/7/edit');

    fireEvent.change(await screen.findByLabelText('Description'), { target: { value: 'My local description' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));
    await waitFor(() => expect(update).toHaveBeenNthCalledWith(1, 7, expect.objectContaining({ expectedVersion: 1 })));
    await screen.findByRole('region', { name: 'Current project version loaded from the server.' });
    fireEvent.click(await screen.findByRole('button', { name: 'Keep my changes' }));
    expect(draftState.get(account.id, 'project-form', '7')?.expectedVersion).toBe(2);

    act(() => store.dispatch(updateLocale('ru')));
    await waitFor(() => expect(detail).toHaveBeenCalledTimes(3));
    await waitFor(() => expect((screen.getByRole('button', { name: 'Сохранить проект' }) as HTMLButtonElement).disabled).toBe(false));

    fireEvent.click(screen.getByRole('button', { name: 'Сохранить проект' }));
    await waitFor(() => expect(update).toHaveBeenNthCalledWith(2, 7, expect.objectContaining({ expectedVersion: 2 })));
    const currentValues = await screen.findByRole('region', { name: 'Актуальная версия проекта загружена с сервера.' });
    expect(currentValues.textContent).toContain('Server title v3');
    expect(currentValues.textContent).toContain('Server description v3');
    fireEvent.click(screen.getByRole('button', { name: 'Оставить мои изменения' }));
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить проект' }));
    await waitFor(() => expect(update).toHaveBeenNthCalledWith(3, 7, expect.objectContaining({ expectedVersion: 3 })));
    await screen.findByRole('heading', { name: 'Server title v3' });
  });

  it('requires explicit comparison before saving a legacy edit draft without a base version', async () => {
    const fresh = { ...project, title: 'Fresh server title', version: 5 };
    draftState.activate(account.id);
    draftState.set(account.id, 'project-form', '7', {
      title: 'Legacy local title',
      description: 'Legacy local description',
      teamId: '3',
      categoryId: '4',
      startDate: project.startDate,
      deadline: project.deadline,
    });
    const update = vi.spyOn(projectApi, 'update').mockResolvedValue({ ...fresh, title: 'Legacy local title', version: 6 });
    vi.spyOn(projectApi, 'detail').mockResolvedValue(fresh);

    setup('/projects/7/edit');
    const currentValues = await screen.findByRole('region', { name: 'Current project version loaded from the server.' });
    expect(currentValues.textContent).toContain('Fresh server title');
    expect((screen.getByRole('button', { name: 'Save project' }) as HTMLButtonElement).disabled).toBe(true);
    expect(update).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Keep my changes' }));
    expect(draftState.get(account.id, 'project-form', '7')?.expectedVersion).toBe(5);
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));
    await waitFor(() => expect(update).toHaveBeenCalledWith(7, expect.objectContaining({ expectedVersion: 5 })));
  });

  it('retains an unknown edit outcome until the user explicitly reconciles it', async () => {
    const update = vi.spyOn(projectApi, 'update').mockRejectedValueOnce(new Error('network outcome unknown'));
    vi.spyOn(projectApi, 'detail')
      .mockResolvedValueOnce(project)
      .mockResolvedValueOnce({ ...project, description: 'My local description', version: 2 });
    setup('/projects/7/edit');
    fireEvent.change(await screen.findByLabelText('Description'), { target: { value: 'My local description' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));

    expect(await screen.findByText(/result is unknown/i)).toBeTruthy();
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('My local description');
    expect((screen.getByRole('button', { name: 'Save project' }) as HTMLButtonElement).disabled).toBe(true);
    expect(update).toHaveBeenCalledOnce();
  });

  it('compares every current editable value before explicitly retrying an unknown update', async () => {
    const nextCategory: CategoryDTO = { id: 5, nameKk: 'Биология', nameRu: 'Биология', nameEn: 'Biology', active: true, version: 1 };
    const current = {
      ...project,
      title: 'Server title after response loss',
      description: 'Current description after response loss',
      categoryId: nextCategory.id,
      startDate: '2026-10-13',
      deadline: '2026-10-29',
      version: 2,
    };
    const update = vi
      .spyOn(projectApi, 'update')
      .mockRejectedValueOnce(new Error('response lost after commit'))
      .mockResolvedValue({ ...current, title: 'Real project', description: 'My local description', version: 3 });
    vi.spyOn(projectApi, 'categories').mockResolvedValue([category, nextCategory]);
    vi.spyOn(projectApi, 'detail').mockResolvedValueOnce(project).mockResolvedValueOnce(current);
    setup('/projects/7/edit');

    fireEvent.change(await screen.findByLabelText('Description'), { target: { value: 'My local description' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));
    expect(await screen.findByText(/result is unknown/i)).toBeTruthy();
    expect(update).toHaveBeenCalledTimes(1);

    const currentValues = await screen.findByRole('region', { name: 'Current project version loaded from the server.' });
    expect(currentValues.textContent).toContain('Server title after response loss');
    expect(currentValues.textContent).toContain('Current description after response loss');
    expect(currentValues.textContent).toContain('Biology');
    expect(currentValues.textContent).toContain('13 Oct 2026');
    expect(currentValues.textContent).toContain('29 Oct 2026');
    expect((screen.getByLabelText('Project title') as HTMLInputElement).value).toBe('Real project');
    expect((screen.getByLabelText('Description') as HTMLTextAreaElement).value).toBe('My local description');
    expect((screen.getByLabelText('Category') as HTMLSelectElement).value).toBe('4');
    expect((screen.getByLabelText('Start date') as HTMLInputElement).value).toBe('2026-10-12');
    expect((screen.getByLabelText('Deadline') as HTMLInputElement).value).toBe('2026-10-20');
    expect((screen.getByRole('button', { name: 'Save project' }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByRole('button', { name: 'Use current values' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'I reviewed the current project; allow another save' })).toBeTruthy();
    expect(update).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: 'I reviewed the current project; allow another save' }));
    expect(draftState.get(account.id, 'project-form', '7')).toMatchObject({
      title: 'Real project',
      description: 'My local description',
      categoryId: '4',
      startDate: '2026-10-12',
      deadline: '2026-10-20',
      guard: 'none',
      expectedVersion: 2,
    });
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));
    await waitFor(() =>
      expect(update).toHaveBeenLastCalledWith(7, {
        title: 'Real project',
        description: 'My local description',
        categoryId: 4,
        startDate: '2026-10-12',
        deadline: '2026-10-20',
        expectedVersion: 2,
      }),
    );
    await screen.findByRole('heading', { name: 'Real project' });
  });

  it('hides stale project values and keeps the conflict draft when access is lost during refresh', async () => {
    vi.spyOn(projectApi, 'update').mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } });
    vi.spyOn(projectApi, 'detail')
      .mockResolvedValueOnce(project)
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 403 } });
    setup('/projects/7/edit');
    fireEvent.change(await screen.findByLabelText('Description'), { target: { value: 'My local description' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save project' }));

    await waitFor(() => expect(screen.queryByLabelText('Project title')).toBeNull());
    expect(screen.queryByText('Server title')).toBeNull();
    expect(draftState.get(account.id, 'project-form', '7')).toMatchObject({
      description: 'My local description',
      guard: 'conflict-update',
      submitted: { description: 'My local description' },
    });
  });

  it('blocks repeat create after an unknown result until an explicit resolution', async () => {
    const create = vi.spyOn(projectApi, 'create').mockRejectedValue(new Error('offline'));
    setup('/projects/new');
    await fillNewProject();
    fireEvent.click(screen.getByRole('button', { name: 'Create project' }));
    expect(await screen.findByText(/result is unknown/i)).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Create project' }) as HTMLButtonElement).disabled).toBe(true);
    expect(create).toHaveBeenCalledTimes(1);
    expect(screen.getByRole('link', { name: 'Review projects' })).toBeTruthy();
  });

  it('opens all eight direct workspace tabs and identifies unavailable sections honestly', async () => {
    setup('/projects/7/files');
    expect(await screen.findByRole('heading', { name: 'Real project' })).toBeTruthy();
    expect(screen.getByRole('navigation', { name: 'Project sections' })).toBeTruthy();
    expect(
      screen.getAllByRole('link', { name: /Overview|Tasks|Milestones|Members|Files|Discussion|Evaluation|AI assistant/ }),
    ).toHaveLength(8);
    expect(await screen.findByRole('heading', { name: 'Attachments' })).toBeTruthy();
    expect(await screen.findByText('No project files are attached.')).toBeTruthy();
  });

  it('renders one assistant heading without the unavailable-section placeholder', async () => {
    vi.spyOn(assistantApi, 'status').mockResolvedValue({ enabled: true, provider: 'inception', model: 'mercury-2.5' });
    setup('/projects/7/assistant');

    expect(await screen.findAllByRole('heading', { name: 'AI assistant', exact: true })).toHaveLength(1);
    expect(document.querySelector('.cf-project-unavailable')).toBeNull();
  });

  it('clears assistant history and draft and reloads status when the same account gets a new session', async () => {
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'session-a');
    const status = vi.spyOn(assistantApi, 'status').mockResolvedValue({ enabled: true, provider: 'inception', model: 'mercury-2.5' });
    let finishFollowup: ((value: Awaited<ReturnType<typeof assistantApi.chat>>) => void) | undefined;
    const chat = vi
      .spyOn(assistantApi, 'chat')
      .mockResolvedValueOnce({
        answer: 'Earlier session answer',
        sources: [],
        contextLimited: false,
        asOf: '2026-10-18T10:00:00Z',
        model: 'mercury-2.5',
      })
      .mockReturnValueOnce(
        new Promise(resolve => {
          finishFollowup = resolve;
        }),
      );
    const { store } = setup('/projects/7/assistant');
    const input = await screen.findByLabelText('Your question');
    fireEvent.change(input, { target: { value: 'First question' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    expect(await screen.findByText('Earlier session answer')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Your question'), { target: { value: 'Pending follow-up' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    expect(await screen.findByRole('button', { name: 'Cancel' })).toBeTruthy();
    expect(chat).toHaveBeenCalledTimes(2);

    advanceAuthSessionEpoch();
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'session-b');
    act(() => store.dispatch(accountUpdated({ account: { ...account }, sessionEpoch: getAuthSessionEpoch() })));

    await waitFor(() => expect(status).toHaveBeenCalledTimes(2));
    expect(screen.queryByText('Earlier session answer')).toBeNull();
    expect(screen.queryByText('Pending follow-up')).toBeNull();
    expect((screen.getByLabelText('Your question') as HTMLTextAreaElement).value).toBe('');
    expect(screen.queryByRole('button', { name: 'Cancel' })).toBeNull();
    await act(async () => {
      finishFollowup?.({
        answer: 'Late old session answer',
        sources: [],
        contextLimited: false,
        asOf: '2026-10-18T10:01:00Z',
        model: 'mercury-2.5',
      });
      await Promise.resolve();
    });
    await waitFor(() => expect(screen.queryByText('Late old session answer')).toBeNull());
  });

  it('renders workspace LocalDate values as numeric kk dates in the supported browser fallback', async () => {
    setup('/projects/7/overview', 'STUDENT', 'kk');

    expect(await screen.findByText('20.10.2026')).toBeTruthy();
    expect(screen.getByText('12.10.2026')).toBeTruthy();
    expect(screen.queryByText('2026 M10 20')).toBeNull();
  });

  it('keeps the file list available to an assigned mentor when a closed-team roster returns 404', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, mentorId: 11 });
    vi.spyOn(attachmentApi, 'list').mockResolvedValue([
      {
        id: 31,
        projectId: 7,
        fileName: 'Research report.pdf',
        mediaType: 'application/pdf',
        sizeBytes: 2048,
        uploadedBy: { id: 12, firstName: 'C', lastName: 'D' },
        uploadedAt: '2026-10-12T08:00:00Z',
        version: 1,
      },
    ]);
    vi.spyOn(teamApi, 'members').mockRejectedValue({ isAxiosError: true, response: { status: 404 } });
    setup('/projects/7/files', 'MENTOR');
    expect(await screen.findByText('Research report.pdf')).toBeTruthy();
    expect(attachmentApi.list).toHaveBeenCalledWith(7, undefined, expect.any(AbortSignal));
    expect(screen.queryByLabelText('Choose a file')).toBeNull();
  });

  it('allows a current team participant to upload only while the roster confirms an open team', async () => {
    setup('/projects/7/files');
    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
  });

  it('allows an assigned mentor and an administrator to upload when the team is open', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, mentorId: 11 });
    const mentorView = setup('/projects/7/files', 'MENTOR');
    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
    mentorView.unmount();
    setup('/projects/7/files', 'ADMIN');
    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
  });

  it('allows a non-leader who is an active effective project member to upload', async () => {
    vi.spyOn(teamApi, 'members').mockResolvedValue([
      { ...leaderRoster[0], user: { id: 99, firstName: 'Other', lastName: 'Leader' } },
      { ...leaderRoster[1], user: { id: 11, firstName: 'A', lastName: 'B' } },
    ]);
    vi.spyOn(projectApi, 'members').mockResolvedValue([{ ...projectMember, user: { id: 11, firstName: 'A', lastName: 'B' } }]);
    setup('/projects/7/files');
    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
  });

  it('does not infer upload access from project authorship when the account is not an effective team member', async () => {
    vi.spyOn(teamApi, 'members').mockResolvedValue([{ ...leaderRoster[0], user: { id: 99, firstName: 'Other', lastName: 'Leader' } }]);
    setup('/projects/7/files');
    expect(await screen.findByRole('heading', { name: 'Attachments' })).toBeTruthy();
    expect(screen.queryByLabelText('Choose a file')).toBeNull();
    expect(screen.getByText('File uploads are unavailable in the current project state or access context.')).toBeTruthy();
  });

  it('mounts the frozen project discussion in the direct discussion tab', async () => {
    setup('/projects/7/discussion');
    expect(await screen.findByRole('heading', { name: 'Project discussion' })).toBeTruthy();
    expect(screen.queryByText('Discussion is not available yet.')).toBeNull();
  });

  it('mounts the real evaluation view in the direct evaluation workspace tab', async () => {
    setup('/projects/7/evaluation', 'MENTOR');
    expect(await screen.findByText('No final evaluation has been recorded for this project.')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Final evaluation' })).toBeTruthy();
  });

  it('mounts initial review actions on overview only for the assigned mentor and a submitted project', async () => {
    const submitted = { ...project, status: 'SUBMITTED' as const, mentorId: 11 };
    vi.spyOn(projectApi, 'detail').mockResolvedValue(submitted);
    vi.spyOn(projectApi, 'summary').mockResolvedValue({ ...summary, status: 'SUBMITTED' });
    setup('/projects/7/overview', 'MENTOR');
    expect(await screen.findByRole('heading', { name: 'Initial review' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Approve project' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Reject project' })).toBeTruthy();
  });

  it('does not mount initial review actions for another mentor', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, status: 'SUBMITTED', mentorId: 99 });
    vi.spyOn(projectApi, 'summary').mockResolvedValue({ ...summary, status: 'SUBMITTED' });
    setup('/projects/7/overview', 'MENTOR');
    expect(await screen.findByRole('heading', { name: 'Overview' })).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Initial review' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Approve project' })).toBeNull();
  });

  it('keeps final evaluation actions on the evaluation tab for the assigned reviewing mentor', async () => {
    vi.spyOn(axios, 'get').mockResolvedValue({ data: { ...account, role: 'MENTOR' } } as never);
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, status: 'REVIEW', mentorId: 11 });
    vi.spyOn(projectApi, 'summary').mockResolvedValue({ ...summary, status: 'REVIEW' });
    setup('/projects/7/evaluation', 'MENTOR');
    expect(await screen.findByRole('button', { name: 'Accept and evaluate' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Return for changes' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Approve project' })).toBeNull();
  });

  it('uses the direct summary for mentors when the optional team roster is unavailable', async () => {
    vi.spyOn(projectApi, 'summary').mockResolvedValue({
      ...summary,
      mentor: { id: 91, firstName: 'Mira', lastName: 'Guide' },
      progressPercent: 35,
    });
    vi.spyOn(teamApi, 'members').mockRejectedValue({ isAxiosError: true, response: { status: 404 } });
    setup('/projects/7/overview', 'MENTOR');
    expect(await screen.findByText('Mira Guide')).toBeTruthy();
    expect(screen.getAllByText('Math')).toHaveLength(2);
    expect(screen.getByText('35% of tasks completed')).toBeTruthy();
    expect(screen.queryByRole('alert', { name: /access/i })).toBeNull();
  });

  it('shows effective current membership separately from immutable submission snapshots', async () => {
    vi.spyOn(projectApi, 'members').mockResolvedValue([projectMember]);
    vi.spyOn(projectApi, 'submissionMembers').mockResolvedValue(submissionHistory);
    setup('/projects/7/members');
    expect(await screen.findByRole('heading', { name: 'Effective project members' })).toBeTruthy();
    expect(screen.getByText('A B — Team leader')).toBeTruthy();
    expect(screen.getAllByText('C D')).toHaveLength(2);
    expect(screen.getByRole('heading', { name: 'Submission history members' })).toBeTruthy();
    expect(screen.getByText('G H — Leader at submission')).toBeTruthy();
  });

  it('adds only a current team member using a freshly read project version', async () => {
    const addMember = vi
      .spyOn(projectApi, 'addMember')
      .mockResolvedValue({ ...projectMember, user: { id: 14, firstName: 'E', lastName: 'F' } });
    setup('/projects/7/members');
    fireEvent.change(await screen.findByLabelText('Current team member'), { target: { value: '14' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add project member' }));
    await waitFor(() => expect(addMember).toHaveBeenCalledWith(7, 14, 1));
  });

  it('preserves a member selection after 409 and enables retry only after explicit reconciliation', async () => {
    const addMember = vi
      .spyOn(projectApi, 'addMember')
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } })
      .mockResolvedValue({ ...projectMember, user: { id: 14, firstName: 'E', lastName: 'F' } });
    setup('/projects/7/members');
    const select = await screen.findByLabelText('Current team member');
    fireEvent.change(select, { target: { value: '14' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add project member' }));
    await waitFor(() => expect(addMember).toHaveBeenCalledTimes(1));
    expect((select as HTMLSelectElement).value).toBe('14');
    expect(screen.getByRole('button', { name: 'Add project member' }).hasAttribute('disabled')).toBe(true);
    fireEvent.click(await screen.findByRole('button', { name: 'Check current members' }));
    await waitFor(() => expect((screen.getByLabelText('Current team member') as HTMLSelectElement).value).toBe('14'));
    fireEvent.click(screen.getByRole('button', { name: 'Add project member' }));
    await waitFor(() => expect(addMember).toHaveBeenCalledTimes(2));
  });

  it('uses exactly the three readiness gates and does not treat a problem flag as a gate', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, status: 'IN_PROGRESS', problemFlag: true });
    vi.spyOn(projectApi, 'readiness').mockResolvedValue({ taskCount: 0, allTasksDone: true, allMilestonesCompleted: true });
    const finalSubmit = vi.spyOn(projectApi, 'finalSubmit');
    setup('/projects/7/overview');
    expect(await screen.findByText('A problem report is recorded for this project; it does not prevent final submission.')).toBeTruthy();
    expect(await screen.findByText('At least one active task exists: 0')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Submit final work' }) as HTMLButtonElement).disabled).toBe(true);
    expect(finalSubmit).not.toHaveBeenCalled();
  });

  it('submits final work with the freshly read project version when all three gates pass', async () => {
    const inProgress = { ...project, status: 'IN_PROGRESS' as const };
    vi.spyOn(projectApi, 'detail').mockResolvedValue(inProgress);
    vi.spyOn(projectApi, 'readiness').mockResolvedValue({ taskCount: 2, allTasksDone: true, allMilestonesCompleted: true });
    const finalSubmit = vi.spyOn(projectApi, 'finalSubmit').mockResolvedValue({ ...inProgress, status: 'REVIEW', version: 2 });
    setup('/projects/7/overview');
    const submitButton = await screen.findByRole('button', { name: 'Submit final work' });
    await waitFor(() => expect((submitButton as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(submitButton);
    await waitFor(() => expect(finalSubmit).toHaveBeenCalledWith(7, 1));
  });

  it('does not repeat an unknown leader action after explicit reconciliation', async () => {
    const action = vi.spyOn(projectApi, 'action').mockRejectedValue(new Error('connection lost'));
    setup('/projects/7/overview');
    fireEvent.click(await screen.findByRole('button', { name: 'Submit for initial review' }));
    expect(
      await screen.findByText('The action result is unknown. Reload current project data before deciding what to do next.'),
    ).toBeTruthy();
    expect(action).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Reload project data' }));
    await waitFor(() =>
      expect((screen.getByRole('button', { name: 'Submit for initial review' }) as HTMLButtonElement).disabled).toBe(false),
    );
    expect(action).toHaveBeenCalledTimes(1);
  });

  it('renders the frozen TaskBoard on the task tab with only effective participants', async () => {
    vi.spyOn(projectApi, 'members').mockResolvedValue([projectMember]);
    setup('/projects/7/tasks');
    expect(await screen.findByRole('heading', { name: 'Tasks' })).toBeTruthy();
    expect(await screen.findByLabelText('Assignee')).toBeTruthy();
    expect(screen.getByRole('option', { name: 'A B' })).toBeTruthy();
    expect(screen.getByRole('option', { name: 'C D' })).toBeTruthy();
    expect(screen.queryByRole('option', { name: 'E F' })).toBeNull();
  });

  it('keeps attachment upload access for the assigned mentor without granting task edits', async () => {
    const submitted = { ...project, status: 'SUBMITTED' as const, mentorId: 11 };
    vi.spyOn(projectApi, 'detail').mockResolvedValue(submitted);
    vi.spyOn(projectApi, 'summary').mockResolvedValue({ ...summary, status: 'SUBMITTED' });
    const task: TaskDTO = {
      id: 81,
      projectId: 7,
      title: 'Review draft',
      description: 'Draft task description',
      assignee: { id: 12, firstName: 'C', lastName: 'D' },
      status: 'TODO',
      priority: 'MEDIUM',
      deadline: '2026-10-20',
      createdByUserId: 11,
      overdue: false,
      version: 1,
      createdAt: '2026-10-12T08:00:00Z',
      updatedAt: '2026-10-12T08:00:00Z',
    };
    vi.spyOn(taskApi, 'list').mockResolvedValue({ content: [task], page: 0, size: 20, totalElements: 1, totalPages: 1 });
    vi.spyOn(taskApi, 'get').mockResolvedValue(task);
    vi.spyOn(taskApi, 'history').mockResolvedValue([]);
    setup('/projects/7/tasks', 'MENTOR');
    fireEvent.click(await screen.findByRole('button', { name: 'List', exact: true }));
    fireEvent.click(await screen.findByRole('button', { name: 'Review draft' }));
    expect(await screen.findByLabelText('Choose a file')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Edit task', exact: true })).toBeNull();
  });

  it('redirects an invalid project tab to the overview', async () => {
    setup('/projects/7/not-a-tab');
    expect(await screen.findByText('Start date')).toBeTruthy();
    expect(screen.queryByText('Project tab not found.')).toBeNull();
  });

  it('does not offer project editing in REVIEW or COMPLETED', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...project, status: 'REVIEW' });
    setup('/projects/7/overview');
    expect(await screen.findByRole('heading', { name: 'Real project' })).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'Edit project' })).toBeNull();
  });
});
