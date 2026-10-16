import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, CommentDTO, MentorFeedbackDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { draftState } from '../shared/draft-state';
import { discussionApi } from './discussion-api';
import { DiscussionTab, TaskDiscussion } from './discussion';

vi.mock('./discussion-api', () => ({
  discussionApi: {
    comments: vi.fn(),
    createComment: vi.fn(),
    updateComment: vi.fn(),
    deleteComment: vi.fn(),
    feedback: vi.fn(),
    createFeedback: vi.fn(),
    problemFlag: vi.fn(),
    project: vi.fn(),
  },
}));

const student: AccountDTO = {
  id: 11,
  firstName: 'Aida',
  lastName: 'Student',
  email: 'aida@example.test',
  role: 'STUDENT',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const mentor: AccountDTO = { ...student, id: 22, role: 'MENTOR', firstName: 'Mira', lastName: 'Mentor' };
const admin: AccountDTO = { ...student, id: 1, role: 'ADMIN', firstName: 'Ada', lastName: 'Admin' };
const project = (overrides: Partial<ProjectDTO> = {}): ProjectDTO => ({
  id: 7,
  teamId: 3,
  categoryId: 4,
  mentorId: mentor.id,
  title: 'Field study',
  description: 'Research',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-10-30',
  createdByUserId: student.id,
  problemFlag: false,
  submissionNumber: 0,
  version: 4,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
  ...overrides,
});
const makeComment = (id: number, text: string, authorId = student.id, taskId?: number): CommentDTO => ({
  id,
  projectId: 7,
  ...(taskId === undefined ? {} : { taskId }),
  author: { id: authorId, firstName: 'Aida', lastName: 'Student' },
  text,
  version: 2,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
});
const feedbackRow: MentorFeedbackDTO = {
  id: 41,
  projectId: 7,
  mentor: { id: mentor.id, firstName: mentor.firstName, lastName: mentor.lastName },
  text: 'Review the sample size.',
  createdAt: '2026-10-12T08:00:00Z',
};

const renderFor = (account: AccountDTO, content: React.ReactNode, language: 'en' | 'ru' | 'kk' = 'en') => {
  draftState.activate(account.id);
  return render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
          locale: { currentLocale: language, loadedKeys: [language], lastChange: 0 },
        },
      })}
    >
      {content}
    </Provider>,
  );
};

const mockReads = (comments: CommentDTO[] = [], feedback: MentorFeedbackDTO[] = []) => {
  vi.mocked(discussionApi.comments).mockResolvedValue(comments);
  vi.mocked(discussionApi.feedback).mockResolvedValue(feedback);
  vi.mocked(discussionApi.project).mockResolvedValue(project());
  vi.mocked(discussionApi.createComment).mockImplementation(request =>
    Promise.resolve(makeComment(90, request.text, student.id, request.taskId)),
  );
  vi.mocked(discussionApi.updateComment).mockImplementation((id, request) => Promise.resolve(makeComment(id, request.text)));
  vi.mocked(discussionApi.deleteComment).mockResolvedValue();
  vi.mocked(discussionApi.createFeedback).mockResolvedValue({ ...feedbackRow, id: 42 });
  vi.mocked(discussionApi.problemFlag).mockImplementation((_id, request) =>
    Promise.resolve(
      project({
        version: 5,
        problemFlag: request.flagged,
        ...(request.flagged ? { problemReason: request.reason, problemByUserId: mentor.id, problemAt: '2026-10-13T08:00:00Z' } : {}),
      }),
    ),
  );
};

beforeEach(() => {
  vi.mocked(discussionApi.comments).mockReset();
  vi.mocked(discussionApi.createComment).mockReset();
  vi.mocked(discussionApi.updateComment).mockReset();
  vi.mocked(discussionApi.deleteComment).mockReset();
  vi.mocked(discussionApi.feedback).mockReset();
  vi.mocked(discussionApi.createFeedback).mockReset();
  vi.mocked(discussionApi.problemFlag).mockReset();
  vi.mocked(discussionApi.project).mockReset();
  mockReads();
});

afterEach(() => {
  vi.restoreAllMocks();
  draftState.clear();
});

describe('project and task discussion UI', () => {
  it('renders user text as text and keeps the project and task comment contexts separate', async () => {
    const unsafe = '<img src=x onerror="window.pwned=true">';
    vi.mocked(discussionApi.comments).mockImplementation((_projectId, taskId) =>
      Promise.resolve(taskId === undefined ? [makeComment(1, unsafe)] : [makeComment(2, 'Task-only note', student.id, taskId)]),
    );
    const projectView = renderFor(student, <DiscussionTab project={project()} onChanged={vi.fn()} />);
    await screen.findByText(unsafe);
    expect(projectView.container.querySelector('img')).toBeNull();
    expect(discussionApi.comments).toHaveBeenCalledWith(7, undefined, expect.any(AbortSignal));
    projectView.unmount();

    renderFor(student, <TaskDiscussion project={project()} taskId={21} />);
    await screen.findByText('Task-only note');
    expect(discussionApi.comments).toHaveBeenLastCalledWith(7, 21, expect.any(AbortSignal));
    expect(screen.queryByText(unsafe)).toBeNull();
  });

  it('posts a scoped student comment with the current project version and confirms only the server response', async () => {
    const changed = vi.fn();
    renderFor(student, <TaskDiscussion project={project()} taskId={21} onChanged={changed} />);
    await screen.findByText('No comments yet.');
    fireEvent.change(screen.getByLabelText('Write a comment'), { target: { value: 'Need one more source.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Post comment' }));

    await waitFor(() =>
      expect(discussionApi.createComment).toHaveBeenCalledWith({
        projectId: 7,
        taskId: 21,
        text: 'Need one more source.',
        expectedVersion: 4,
      }),
    );
    expect(await screen.findByText('Need one more source.')).toBeTruthy();
    expect(changed).toHaveBeenCalledOnce();
  });

  it('keeps administrators read-only for creation but allows moderation only outside REVIEW', async () => {
    vi.mocked(discussionApi.comments).mockResolvedValue([makeComment(4, 'Needs moderation.', 19)]);
    const { rerender } = renderFor(admin, <DiscussionTab project={project()} onChanged={vi.fn()} />);
    await screen.findByText('Needs moderation.');
    expect(screen.queryByLabelText('Write a comment')).toBeNull();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeTruthy();

    rerender(
      <Provider
        store={configureStore({
          reducer: { authentication, locale },
          preloadedState: {
            authentication: { ...initialState, account: admin, isAuthenticated: true, sessionHasBeenFetched: true },
            locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
          },
        })}
      >
        <DiscussionTab project={project({ status: 'REVIEW' })} onChanged={vi.fn()} />
      </Provider>,
    );
    await screen.findByText('Needs moderation.');
    expect(screen.queryByRole('button', { name: 'Delete' })).toBeNull();
  });

  it('clears private messages immediately when the account changes and the new read is denied', async () => {
    vi.mocked(discussionApi.comments).mockResolvedValue([makeComment(5, 'Private project note.', student.id, 21)]);
    const view = renderFor(student, <TaskDiscussion project={project()} taskId={21} />);
    await screen.findByText('Private project note.');
    vi.mocked(discussionApi.comments).mockRejectedValue(
      Object.assign(new Error('denied'), { isAxiosError: true, response: { status: 403 } }),
    );
    const nextAccount = { ...student, id: 13, firstName: 'Other', lastName: 'Student' };
    view.rerender(
      <Provider
        store={configureStore({
          reducer: { authentication, locale },
          preloadedState: {
            authentication: { ...initialState, account: nextAccount, isAuthenticated: true, sessionHasBeenFetched: true },
            locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
          },
        })}
      >
        <TaskDiscussion project={project()} taskId={21} />
      </Provider>,
    );
    expect(screen.queryByText('Private project note.')).toBeNull();
    await screen.findByText('This discussion is unavailable for your account.');
  });

  it('keeps completed-project comments read-only', async () => {
    vi.mocked(discussionApi.comments).mockResolvedValue([makeComment(6, 'Archived note.', student.id, 21)]);
    renderFor(student, <TaskDiscussion project={project({ status: 'COMPLETED' })} taskId={21} />);
    await screen.findByText('Archived note.');
    expect(screen.queryByLabelText('Write a comment')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Edit' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Delete' })).toBeNull();
  });

  it('keeps an unavailable comment edit draft available for copying after an explicit refresh', async () => {
    const conflict = Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409 } });
    vi.mocked(discussionApi.comments)
      .mockResolvedValueOnce([makeComment(12, 'Original text.', student.id, 21)])
      .mockResolvedValueOnce([]);
    vi.mocked(discussionApi.updateComment).mockRejectedValueOnce(conflict);
    renderFor(student, <TaskDiscussion project={project()} taskId={21} />);
    await screen.findByText('Original text.');
    fireEvent.click(screen.getByRole('button', { name: 'Edit' }));
    const edit = screen.getByLabelText('Edit') as HTMLTextAreaElement;
    fireEvent.change(edit, { target: { value: 'Keep these revised notes.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save changes' }));
    await screen.findByText(/server version changed/i);
    fireEvent.click(screen.getByRole('button', { name: 'Refresh server data' }));

    const recovered = (await screen.findByLabelText('Saved text from the unavailable comment')) as HTMLTextAreaElement;
    expect(recovered.value).toBe('Keep these revised notes.');
    expect(recovered.readOnly).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Acknowledge current data' }));
    expect((screen.getByLabelText('Saved text from the unavailable comment') as HTMLTextAreaElement).value).toBe(
      'Keep these revised notes.',
    );
  });

  it('requires explicit refresh and acknowledgement before retrying an unknown comment write', async () => {
    vi.mocked(discussionApi.createComment).mockRejectedValue(new Error('network lost'));
    renderFor(student, <TaskDiscussion project={project()} taskId={21} />);
    await screen.findByText('No comments yet.');
    const input = screen.getByLabelText('Write a comment');
    fireEvent.change(input, { target: { value: 'Keep this draft.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Post comment' }));
    await screen.findByText(/result is not known/i);

    expect((input as HTMLTextAreaElement).value).toBe('Keep this draft.');
    expect(discussionApi.createComment).toHaveBeenCalledOnce();
    fireEvent.click(screen.getByRole('button', { name: 'Refresh server data' }));
    await screen.findByText(/current server data is shown/i);
    expect(discussionApi.createComment).toHaveBeenCalledOnce();
    fireEvent.click(screen.getByRole('button', { name: /reviewed the refreshed discussion/i }));
    expect((screen.getByRole('button', { name: 'Post comment' }) as HTMLButtonElement).disabled).toBe(false);
    expect(discussionApi.createComment).toHaveBeenCalledOnce();
  });

  it('shows a localized field error and preserves the comment draft on a 400 response', async () => {
    vi.mocked(discussionApi.createComment).mockRejectedValueOnce(
      Object.assign(new Error('invalid text'), { isAxiosError: true, response: { status: 400 } }),
    );
    renderFor(student, <TaskDiscussion project={project()} taskId={21} />, 'ru');
    await screen.findByText('Комментариев пока нет.');
    const input = screen.getByLabelText('Написать комментарий');
    fireEvent.change(input, { target: { value: 'Keep this text after validation.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Отправить комментарий' }));

    await screen.findByText('Проверьте сообщение и попробуйте ещё раз.');
    expect((input as HTMLTextAreaElement).value).toBe('Keep this text after validation.');
    expect(screen.queryByText('Check the highlighted message and try again.')).toBeNull();
  });

  it('preserves a 409 draft and requires an explicit server-version rebase', async () => {
    const conflict = Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409 } });
    let projectReads = 0;
    vi.mocked(discussionApi.createComment)
      .mockRejectedValueOnce(conflict)
      .mockImplementationOnce(request => Promise.resolve(makeComment(91, request.text, student.id, request.taskId)));
    vi.mocked(discussionApi.project).mockImplementation(() => {
      projectReads += 1;
      return Promise.resolve(project({ version: projectReads === 1 ? 4 : 8 }));
    });
    renderFor(student, <TaskDiscussion project={project()} taskId={21} />);
    await screen.findByText('No comments yet.');
    const input = screen.getByLabelText('Write a comment');
    fireEvent.change(input, { target: { value: 'Preserve this after conflict.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Post comment' }));
    await screen.findByText(/server version changed/i);
    expect((input as HTMLTextAreaElement).value).toBe('Preserve this after conflict.');
    fireEvent.click(screen.getByRole('button', { name: 'Refresh server data' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Rebase this saved draft' }));
    fireEvent.click(screen.getByRole('button', { name: 'Post comment' }));
    await waitFor(() =>
      expect(discussionApi.createComment).toHaveBeenLastCalledWith({
        projectId: 7,
        taskId: 21,
        text: 'Preserve this after conflict.',
        expectedVersion: 8,
      }),
    );
    expect(discussionApi.createComment).toHaveBeenCalledTimes(2);
  });

  it('lets only the current mentor publish feedback and manage the project flag, with clear sent without a reason', async () => {
    const changed = vi.fn();
    vi.mocked(discussionApi.feedback).mockResolvedValue([feedbackRow]);
    renderFor(mentor, <DiscussionTab project={project({ status: 'REVIEW' })} onChanged={changed} />);
    await screen.findByText('No comments yet.');
    expect(await screen.findByText('Review the sample size.')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Write standalone feedback'), { target: { value: 'Retain the sample notes.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Publish feedback' }));
    await waitFor(() => expect(discussionApi.createFeedback).toHaveBeenCalledWith(7, { text: 'Retain the sample notes.' }));

    fireEvent.change(screen.getByLabelText('Reason'), { target: { value: 'Missing citations.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Mark a problem' }));
    await waitFor(() =>
      expect(discussionApi.problemFlag).toHaveBeenCalledWith(7, {
        flagged: true,
        reason: 'Missing citations.',
        expectedVersion: 4,
      }),
    );
    fireEvent.click(await screen.findByRole('button', { name: 'Clear problem flag' }));
    await waitFor(() => expect(discussionApi.problemFlag).toHaveBeenLastCalledWith(7, { flagged: false, expectedVersion: 5 }));
    expect(changed).toHaveBeenCalled();
  });

  it('renders all visible labels from one selected locale', async () => {
    renderFor(student, <DiscussionTab project={project()} onChanged={vi.fn()} />, 'kk');
    await screen.findByRole('heading', { name: 'Жоба талқылауы' });
    expect(screen.getByRole('heading', { name: 'Пікірлер' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Жетекшінің пікірі' })).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Комментарии' })).toBeNull();
  });
});
