import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, MentorBriefResponseDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { assistantApi } from './assistant-api';
import { MentorAiBriefCard } from './mentor-ai-brief-card';

const account: AccountDTO = {
  id: 21,
  firstName: 'M',
  lastName: 'N',
  email: 'm@example.test',
  role: 'MENTOR',
  preferredLocale: 'en',
  enabled: true,
  version: 1,
};
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Real project',
  description: 'Study',
  status: 'REVIEW',
  startDate: '2026-10-12',
  deadline: '2026-12-20',
  createdByUserId: 11,
  mentorId: 21,
  problemFlag: false,
  submissionNumber: 1,
  version: 1,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};
const brief: MentorBriefResponseDTO = {
  summary: '<b>Summary</b> text',
  risksAndReturns: 'Two returns',
  teamBalance: 'Uneven',
  suggestedQuestions: [
    {
      question: 'Why was task 5 returned?',
      sources: [{ id: 'task:5', type: 'TASK', title: 'Task five', url: '/projects/7/tasks?task=5' }],
    },
    { question: 'Q2?', sources: [{ id: 'project:7', type: 'PROJECT', title: 'Real project', url: '/projects/7/overview' }] },
    { question: 'Q3?', sources: [{ id: 'milestone:9', type: 'MILESTONE', title: 'Beta', url: '/projects/7/milestones?milestoneId=9' }] },
    { question: 'Forged?', sources: [{ id: 'task:5', type: 'TASK', title: 'Evil', url: 'https://evil.example/x' }] },
  ],
  contextLimited: false,
  asOf: '2026-12-01T10:00:00Z',
  provider: 'openrouter',
  model: 'openrouter/free',
};

const setup = (currentLocale: 'kk' | 'ru' | 'en' = 'en', collapsible = false) => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale, loadedKeys: [currentLocale], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MentorAiBriefCard project={project} collapsible={collapsible} />
    </Provider>,
  );
};

beforeEach(() => {
  window.sessionStorage.clear();
  vi.spyOn(assistantApi, 'status').mockResolvedValue({ enabled: true, provider: 'inception', model: 'mercury-2.5' });
  vi.spyOn(assistantApi, 'mentorBrief').mockResolvedValue(brief);
});
afterEach(() => vi.restoreAllMocks());

describe('MentorAiBriefCard', () => {
  it('does not call the AI endpoint until the user clicks, then renders text, badge and validated sources', async () => {
    setup();
    const button = await screen.findByRole('button', { name: 'Generate brief' });
    await waitFor(() => expect((button as HTMLButtonElement).disabled).toBe(false));
    expect(assistantApi.mentorBrief).not.toHaveBeenCalled();
    fireEvent.click(button);
    expect(await screen.findByText('<b>Summary</b> text')).toBeTruthy();
    expect(assistantApi.mentorBrief).toHaveBeenCalledWith(7, { locale: 'en' }, expect.any(AbortSignal));
    expect(screen.getByTestId('mentor-brief-badge').textContent).toContain('openrouter');
    expect(screen.getByTestId('mentor-brief-badge').textContent).toContain('openrouter/free');
    expect(screen.getByRole('link', { name: 'Task: Task five' }).getAttribute('href')).toBe('/projects/7/tasks?task=5');
    expect(screen.getByRole('link', { name: 'Project: Real project' }).getAttribute('href')).toBe('/projects/7/overview');
    expect(screen.getByRole('link', { name: 'Milestone: Beta' }).getAttribute('href')).toBe('/projects/7/milestones?milestoneId=9');
    expect(screen.queryByRole('link', { name: /Evil/ })).toBeNull();
    expect(screen.getByRole('button', { name: 'Regenerate brief' })).toBeTruthy();
  });

  it('caches the result in sessionStorage and restores it without a request', async () => {
    const first = setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Generate brief' }));
    await screen.findByText('Two returns');
    first.unmount();
    vi.mocked(assistantApi.mentorBrief).mockClear();
    setup();
    expect(await screen.findByText('Two returns')).toBeTruthy();
    expect(assistantApi.mentorBrief).not.toHaveBeenCalled();
  });

  it('keeps working when sessionStorage throws', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Generate brief' }));
    expect(await screen.findByText('Two returns')).toBeTruthy();
  });

  it('shows a localized message for a rate limit and keeps the button usable', async () => {
    vi.mocked(assistantApi.mentorBrief).mockRejectedValue({ response: { status: 429, data: { code: 'assistant.rateLimited' } } });
    setup('ru');
    fireEvent.click(await screen.findByRole('button', { name: 'Создать сводку' }));
    expect((await screen.findByRole('alert')).textContent).toContain('Слишком много запросов');
    expect((screen.getByRole('button', { name: 'Создать сводку' }) as HTMLButtonElement).disabled).toBe(false);
  });

  it('disables generation when the assistant is not enabled', async () => {
    vi.mocked(assistantApi.status).mockResolvedValue({ enabled: false, provider: 'inception', model: 'mercury-2.5' });
    setup();
    expect(await screen.findByText('The assistant is not enabled for this project.')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Generate brief' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it.each([
    ['en', 'AI pre-review brief'],
    ['ru', 'ИИ-сводка перед проверкой'],
    ['kk', 'Тексеру алдындағы AI жиынтығы'],
  ] as const)('labels the card in %s', async (selected, title) => {
    setup(selected);
    expect(await screen.findByText(title)).toBeTruthy();
  });

  it('renders as a collapsed details panel in the overview', () => {
    const { container } = setup('en', true);
    const details = container.querySelector('details');
    expect(details).toBeTruthy();
    expect(details?.hasAttribute('open')).toBe(false);
    expect(assistantApi.mentorBrief).not.toHaveBeenCalled();
  });
});
