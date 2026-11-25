import React from 'react';
import axios from 'axios';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AccountDTO, EvaluationDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { projectApi } from '../projects/project-api';
import { EvaluationTab } from './evaluation-tab';

const account: AccountDTO = {
  id: 11,
  firstName: 'Mira',
  lastName: 'Guide',
  email: 'mentor@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};

const reviewProject: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  mentorId: 11,
  title: 'Research project',
  description: 'Project description',
  status: 'REVIEW',
  startDate: '2026-10-12',
  deadline: '2026-10-20',
  createdByUserId: 12,
  problemFlag: false,
  submissionNumber: 1,
  version: 5,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};

const completedProject: ProjectDTO = { ...reviewProject, status: 'COMPLETED', version: 6 };

const savedEvaluation: EvaluationDTO = {
  id: 91,
  projectId: 7,
  mentor: { id: 11, firstName: 'Mira', lastName: 'Guide' },
  ideaScore: 13,
  implementationScore: 27,
  taskScore: 18,
  technicalScore: 17,
  presentationScore: 14,
  totalScore: 89,
  feedback: 'The result meets the project goals.',
  createdAt: '2026-10-13T08:00:00Z',
  updatedAt: '2026-10-13T08:00:00Z',
  version: 1,
};

const rubric = [
  ['Idea and relevance (0–15)', 15],
  ['Implementation quality (0–30)', 30],
  ['Task execution (0–20)', 20],
  ['Technical quality (0–20)', 20],
  ['Presentation and documentation (0–15)', 15],
] as const;

const setup = (project = reviewProject, role: AccountDTO['role'] = 'MENTOR', accountId = 11) => {
  const currentAccount = { ...account, id: accountId, role };
  return render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: { ...initialState, account: currentAccount, isAuthenticated: true, sessionHasBeenFetched: true },
          locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
        },
      })}
    >
      <EvaluationTab project={project} onChanged={vi.fn()} />
    </Provider>,
  );
};

const openEvaluationForm = async () => {
  fireEvent.click(await screen.findByRole('button', { name: 'Accept and evaluate' }));
  expect(await screen.findByRole('group', { name: 'Evaluation rubric' })).toBeTruthy();
};

const fillScores = (values: number[]) => {
  for (const [index, [label]] of rubric.entries()) {
    fireEvent.change(screen.getByLabelText(label), { target: { value: String(values[index]) } });
  }
};

const fillValidEvaluation = (values = [13, 27, 18, 17, 14]) => {
  fillScores(values);
  fireEvent.change(screen.getByLabelText('Feedback'), { target: { value: 'The result meets the project goals.' } });
};

beforeEach(() => {
  vi.spyOn(axios, 'get').mockResolvedValue({ data: account } as never);
  vi.spyOn(projectApi, 'detail').mockResolvedValue(reviewProject);
  vi.spyOn(projectApi, 'evaluation').mockRejectedValue({ isAxiosError: true, response: { status: 404 } });
  vi.spyOn(projectApi, 'returnForChanges').mockResolvedValue({ ...reviewProject, status: 'IN_PROGRESS', version: 6 });
  vi.spyOn(projectApi, 'acceptAndEvaluate').mockResolvedValue(savedEvaluation);
});

afterEach(() => vi.restoreAllMocks());

describe('project evaluation', () => {
  it('does not submit when the project version changed before the request', async () => {
    vi.mocked(projectApi.detail)
      .mockResolvedValueOnce(reviewProject)
      .mockResolvedValue({ ...reviewProject, version: 6 });
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    expect(await screen.findByText('The project changed. Check its current version before deciding whether to submit again.')).toBeTruthy();
    expect(projectApi.acceptAndEvaluate).not.toHaveBeenCalled();
    expect((screen.getByLabelText('Feedback') as HTMLTextAreaElement).value).toBe('The result meets the project goals.');
  });

  it('hides the evaluation form when the session account changes before submission', async () => {
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    vi.mocked(axios.get).mockResolvedValue({ data: { ...account, id: 99 } } as never);
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    await waitFor(() => expect(screen.queryByRole('group', { name: 'Evaluation rubric' })).toBeNull());
    expect(projectApi.acceptAndEvaluate).not.toHaveBeenCalled();
  });

  it('preserves the reason when the server rejects returning a project', async () => {
    vi.mocked(projectApi.returnForChanges).mockRejectedValue({ isAxiosError: true, response: { status: 400 } });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Return for changes' }));
    fireEvent.change(screen.getByLabelText('Reason for requested changes'), { target: { value: 'Please revise the method.' } });
    fireEvent.click(screen.getByRole('button', { name: 'Confirm return' }));
    expect(await screen.findByText('Could not return the project. Your reason is preserved.')).toBeTruthy();
    expect((screen.getByLabelText('Reason for requested changes') as HTMLTextAreaElement).value).toBe('Please revise the method.');
    expect(projectApi.returnForChanges).toHaveBeenCalledOnce();
  });

  it('clears the evaluation form if access is revoked during submission', async () => {
    vi.mocked(projectApi.acceptAndEvaluate).mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    await waitFor(() => expect(screen.queryByRole('group', { name: 'Evaluation rubric' })).toBeNull());
    expect(projectApi.acceptAndEvaluate).toHaveBeenCalledOnce();
    expect(screen.queryByText('The result meets the project goals.')).toBeNull();
  });

  it('shows a confirmed completed evaluation after a lost acceptance response', async () => {
    vi.mocked(projectApi.detail)
      .mockResolvedValueOnce(reviewProject)
      .mockResolvedValueOnce(reviewProject)
      .mockResolvedValue(completedProject);
    vi.mocked(projectApi.acceptAndEvaluate).mockRejectedValue(new Error('connection lost'));
    vi.mocked(projectApi.evaluation).mockResolvedValue(savedEvaluation);
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    expect(await screen.findByText('89 / 100')).toBeTruthy();
    expect(projectApi.acceptAndEvaluate).toHaveBeenCalledOnce();
  });
  it('shows a preliminary 89 and then only the server-returned evaluation after atomic acceptance', async () => {
    const accept = vi.spyOn(projectApi, 'acceptAndEvaluate');
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    expect((await screen.findByLabelText('Preliminary total')).textContent).toContain('89 / 100');
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));

    await waitFor(() =>
      expect(accept).toHaveBeenCalledWith(
        7,
        {
          ideaScore: 13,
          implementationScore: 27,
          taskScore: 18,
          technicalScore: 17,
          presentationScore: 14,
          feedback: 'The result meets the project goals.',
          expectedVersion: 5,
        },
        expect.any(AbortSignal),
      ),
    );
    expect(await screen.findByText('89 / 100')).toBeTruthy();
    for (const score of [13, 27, 18, 17, 14]) expect(screen.getByText(String(score))).toBeTruthy();
    expect(screen.getByText('The result meets the project goals.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /save evaluation/i })).toBeNull();
  });

  it('accepts all-zero scores and previews zero', async () => {
    setup();
    await openEvaluationForm();
    fillValidEvaluation([0, 0, 0, 0, 0]);
    expect((await screen.findByLabelText('Preliminary total')).textContent).toContain('0 / 100');
    expect((screen.getByRole('button', { name: 'Accept and complete' }) as HTMLButtonElement).disabled).toBe(false);
  });

  it('previews the maximum score as 100', async () => {
    setup();
    await openEvaluationForm();
    fillValidEvaluation([15, 30, 20, 20, 15]);
    expect((await screen.findByLabelText('Preliminary total')).textContent).toContain('100 / 100');
  });

  it('requires nonblank feedback and rejects it without sending a request', async () => {
    const accept = vi.spyOn(projectApi, 'acceptAndEvaluate');
    setup();
    await openEvaluationForm();
    fillScores([13, 27, 18, 17, 14]);
    fireEvent.change(screen.getByLabelText('Feedback'), { target: { value: '   ' } });

    expect((screen.getByRole('button', { name: 'Accept and complete' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    expect(accept).not.toHaveBeenCalled();
  });

  it.each([
    ['blank', [13, 27, '', 17, 14]],
    ['fractional', [13, 27, '18.5', 17, 14]],
    ['out of range', [16, 27, 18, 17, 14]],
  ])('does not preview or submit a %s rubric value', async (_case, values) => {
    const accept = vi.spyOn(projectApi, 'acceptAndEvaluate');
    setup();
    await openEvaluationForm();
    for (const [index, [label]] of rubric.entries()) {
      fireEvent.change(screen.getByLabelText(label), { target: { value: String(values[index]) } });
    }
    fireEvent.change(screen.getByLabelText('Feedback'), { target: { value: 'A complete review.' } });

    expect(screen.queryByLabelText('Preliminary total')).toBeNull();
    expect((screen.getByRole('button', { name: 'Accept and complete' }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    expect(accept).not.toHaveBeenCalled();
  });

  it('shows final evaluation read-only to students and administrators', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue(completedProject);
    vi.spyOn(projectApi, 'evaluation').mockResolvedValue(savedEvaluation);

    for (const role of ['STUDENT', 'ADMIN'] as const) {
      const view = setup(completedProject, role);
      expect(await screen.findByText('89 / 100')).toBeTruthy();
      expect(screen.getByText('The result meets the project goals.')).toBeTruthy();
      expect(screen.queryByRole('button', { name: /accept|return/i })).toBeNull();
      view.unmount();
    }
  });

  it('does not show mentor actions when the fresh project assigns another mentor', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue({ ...reviewProject, mentorId: 29 });
    setup();
    expect(await screen.findByText('Final review is not available for this account.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /accept|return/i })).toBeNull();
  });

  it('keeps REVIEW unchanged when the mentor cancels the evaluation form', async () => {
    const accept = vi.spyOn(projectApi, 'acceptAndEvaluate');
    const returnForChanges = vi.spyOn(projectApi, 'returnForChanges');
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));

    expect(await screen.findByText('No final evaluation has been recorded for this project.')).toBeTruthy();
    expect(accept).not.toHaveBeenCalled();
    expect(returnForChanges).not.toHaveBeenCalled();
    await openEvaluationForm();
    expect((screen.getByLabelText('Feedback') as HTMLTextAreaElement).value).toBe('The result meets the project goals.');
  });

  it('preserves the full draft and shows server field errors after a 400', async () => {
    vi.spyOn(projectApi, 'acceptAndEvaluate').mockRejectedValue({
      isAxiosError: true,
      response: { status: 400, data: { fieldErrors: [{ field: 'taskScore', code: 'Max' }] } },
    });
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));

    expect(await screen.findByText('Enter a whole number within the allowed range.')).toBeTruthy();
    expect((screen.getByLabelText('Task execution (0–20)') as HTMLInputElement).value).toBe('18');
    expect((screen.getByLabelText('Feedback') as HTMLTextAreaElement).value).toBe('The result meets the project goals.');
  });

  it('requires explicit reconciliation after a conflict and keeps every form value', async () => {
    const read = vi
      .spyOn(projectApi, 'detail')
      .mockResolvedValueOnce(reviewProject)
      .mockResolvedValueOnce(reviewProject)
      .mockResolvedValueOnce({ ...reviewProject, version: 6 })
      .mockResolvedValue({ ...reviewProject, version: 6 });
    const accept = vi
      .spyOn(projectApi, 'acceptAndEvaluate')
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } })
      .mockResolvedValue(savedEvaluation);
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    expect(await screen.findByText('The project changed. Check its current version before deciding whether to submit again.')).toBeTruthy();
    expect(accept).toHaveBeenCalledTimes(1);
    expect((screen.getByLabelText('Feedback') as HTMLTextAreaElement).value).toBe('The result meets the project goals.');

    fireEvent.click(screen.getByRole('button', { name: 'Reload current project' }));
    await waitFor(() => expect(read).toHaveBeenCalledTimes(3));
    for (const [index, [criterion]] of rubric.entries()) {
      expect((screen.getByLabelText(criterion) as HTMLInputElement).value).toBe(String([13, 27, 18, 17, 14][index]));
    }
    expect(accept).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));
    await waitFor(() =>
      expect(accept).toHaveBeenLastCalledWith(7, expect.objectContaining({ expectedVersion: 6 }), expect.any(AbortSignal)),
    );
  });

  it('re-reads project and evaluation after an unknown write without retrying automatically', async () => {
    const readEvaluation = vi.spyOn(projectApi, 'evaluation');
    const accept = vi.spyOn(projectApi, 'acceptAndEvaluate').mockRejectedValueOnce(new Error('connection lost'));
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));

    expect(
      await screen.findByText(
        'The project remains in review and no evaluation is saved. Review your draft before deciding whether to submit again.',
      ),
    ).toBeTruthy();
    await waitFor(() => expect(readEvaluation).toHaveBeenCalledWith(7, expect.any(AbortSignal)));
    expect(accept).toHaveBeenCalledTimes(1);
    expect((screen.getByLabelText('Feedback') as HTMLTextAreaElement).value).toBe('The result meets the project goals.');
    expect(screen.getByText('No final evaluation has been recorded for this project.')).toBeTruthy();
  });

  it('shows completed evaluation read errors instead of a not-yet-evaluated state', async () => {
    vi.spyOn(projectApi, 'detail').mockResolvedValue(completedProject);
    vi.spyOn(projectApi, 'evaluation').mockRejectedValue({ isAxiosError: true, response: { status: 503 } });
    setup(completedProject, 'ADMIN');
    expect(await screen.findByText('Could not load the final evaluation.')).toBeTruthy();
    expect(screen.queryByText('No final evaluation has been recorded for this project.')).toBeNull();
  });

  it('hides an old evaluation as soon as a new project version cannot be read', async () => {
    const currentAccount = { ...account, role: 'ADMIN' as const };
    const store = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, account: currentAccount, isAuthenticated: true, sessionHasBeenFetched: true },
        locale: { currentLocale: 'en', loadedKeys: ['en'], lastChange: 0 },
      },
    });
    vi.mocked(axios.get).mockResolvedValue({ data: currentAccount } as never);
    vi.mocked(projectApi.detail).mockResolvedValue(completedProject);
    vi.mocked(projectApi.evaluation).mockResolvedValue(savedEvaluation);
    const view = render(
      <Provider store={store}>
        <EvaluationTab project={completedProject} onChanged={vi.fn()} />
      </Provider>,
    );
    expect(await screen.findByText('89 / 100')).toBeTruthy();

    vi.mocked(projectApi.detail).mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    view.rerender(
      <Provider store={store}>
        <EvaluationTab project={{ ...completedProject, version: 7 }} onChanged={vi.fn()} />
      </Provider>,
    );

    expect(await screen.findByText('Could not load the final evaluation.')).toBeTruthy();
    expect(screen.queryByText('89 / 100')).toBeNull();
  });

  it('returns the project to IN_PROGRESS only after entering a reason', async () => {
    const returnForChanges = vi.spyOn(projectApi, 'returnForChanges');
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Return for changes' }));
    fireEvent.change(screen.getByLabelText('Reason for requested changes'), { target: { value: '  Please revise the method.  ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Confirm return' }));

    await waitFor(() =>
      expect(returnForChanges).toHaveBeenCalledWith(
        7,
        { expectedVersion: 5, reason: 'Please revise the method.' },
        expect.any(AbortSignal),
      ),
    );
    expect(await screen.findByText('Project returned to IN_PROGRESS.')).toBeTruthy();
  });

  it('rechecks the current account role before submitting after the form was opened', async () => {
    const accept = vi.spyOn(projectApi, 'acceptAndEvaluate');
    setup();
    await openEvaluationForm();
    fillValidEvaluation();
    vi.mocked(axios.get).mockResolvedValue({ data: { ...account, role: 'STUDENT' } } as never);
    fireEvent.click(screen.getByRole('button', { name: 'Accept and complete' }));

    expect(await screen.findByText('Final review is not available for this account.')).toBeTruthy();
    expect(accept).not.toHaveBeenCalled();
  });
});
