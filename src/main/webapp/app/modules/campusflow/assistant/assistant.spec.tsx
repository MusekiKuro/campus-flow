import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { AccountDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { assistantApi } from './assistant-api';
import { AssistantTab } from './assistant-tab';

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
const project: ProjectDTO = {
  id: 7,
  teamId: 3,
  categoryId: 4,
  title: 'Real project',
  description: 'Study',
  status: 'IN_PROGRESS',
  startDate: '2026-10-12',
  deadline: '2026-10-20',
  createdByUserId: 11,
  problemFlag: false,
  submissionNumber: 0,
  version: 1,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};

const setup = (currentLocale: 'kk' | 'ru' | 'en' = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale, loadedKeys: [currentLocale], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <AssistantTab project={project} />
    </Provider>,
  );
};

beforeEach(() => {
  vi.spyOn(assistantApi, 'status').mockResolvedValue({ enabled: true, provider: 'inception', model: 'mercury-2.5' });
  vi.spyOn(assistantApi, 'chat').mockResolvedValue({
    answer: '<script>alert(1)</script>\nStatus is current.',
    sources: [{ id: 'project:7', type: 'PROJECT', title: 'Real project', url: '/projects/7/overview' }],
    contextLimited: false,
    asOf: '2026-10-18T10:00:00Z',
    model: 'mercury-2.5',
  });
});
afterEach(() => vi.restoreAllMocks());

describe('project assistant', () => {
  it.each([
    ['en', 'AI assistant'],
    ['ru', 'ИИ-помощник'],
    ['kk', 'AI көмекші'],
  ] as const)('labels the workspace tab in %s', async (selectedLocale, title) => {
    setup(selectedLocale);
    expect(await screen.findByRole('heading', { name: title })).toBeTruthy();
  });

  it.each([
    ['en', /Inception AI.*OpenRouter.*model providers.*errors/i],
    ['ru', /Inception AI.*OpenRouter.*провайдерам моделей.*ошибки/i],
    ['kk', /Inception AI.*OpenRouter.*модель провайдерлеріне.*қателер/i],
  ] as const)('discloses both routes and model providers before sending in %s', async (selectedLocale, disclosure) => {
    setup(selectedLocale);
    expect(await screen.findByText(disclosure)).toBeTruthy();
    expect(assistantApi.chat).not.toHaveBeenCalled();
  });

  it('sends a question with completed history, renders answer as text, and links only validated project sources', async () => {
    setup();
    fireEvent.change(await screen.findByLabelText('Your question'), { target: { value: 'What is the status?' } });
    fireEvent.keyDown(screen.getByLabelText('Your question'), { key: 'Enter' });
    expect(screen.getByLabelText('Your question')).toBeTruthy();
    fireEvent.keyDown(screen.getByLabelText('Your question'), { key: 'Enter', ctrlKey: true });
    expect(
      await screen.findByText((_content, element) => element?.textContent === '<script>alert(1)</script>\nStatus is current.'),
    ).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
    expect(screen.getByRole('link', { name: 'Project: Real project' }).getAttribute('href')).toBe('/projects/7/overview');
    expect(assistantApi.chat).toHaveBeenCalledWith(
      7,
      expect.objectContaining({ question: 'What is the status?', locale: 'en', history: [] }),
      expect.any(AbortSignal),
    );
  });

  it('preserves the question after a failed request and offers cancellation while loading', async () => {
    let rejectRequest: ((reason: unknown) => void) | undefined;
    vi.spyOn(assistantApi, 'chat').mockReturnValue(
      new Promise((_resolve, reject) => {
        rejectRequest = reject;
      }),
    );
    setup();
    const input = await screen.findByLabelText('Your question');
    fireEvent.change(input, { target: { value: 'Keep this question' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    expect(await screen.findByRole('button', { name: 'Cancel' })).toBeTruthy();
    rejectRequest?.({ response: { data: { code: 'assistant.timeout' } } });
    expect(await screen.findByRole('alert')).toBeTruthy();
    await waitFor(() => expect((screen.getByLabelText('Your question') as HTMLTextAreaElement).value).toBe('Keep this question'));
  });

  it('drops a late answer after clearing an in-flight conversation', async () => {
    let resolveRequest: ((value: Awaited<ReturnType<typeof assistantApi.chat>>) => void) | undefined;
    vi.spyOn(assistantApi, 'chat').mockReturnValue(
      new Promise(resolve => {
        resolveRequest = resolve;
      }),
    );
    setup();
    const input = await screen.findByLabelText('Your question');
    fireEvent.change(input, { target: { value: 'Do not keep this' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Clear conversation' }));
    resolveRequest?.({
      answer: 'stale answer',
      sources: [],
      contextLimited: false,
      asOf: '2026-10-18T10:00:00Z',
      model: 'mercury-2.5',
    });
    await waitFor(() => expect((screen.getByLabelText('Your question') as HTMLTextAreaElement).value).toBe(''));
    expect(screen.queryByText('stale answer')).toBeNull();
    expect(screen.getByText('Your conversation appears here.')).toBeTruthy();
  });

  it('shows a clear disabled state without rendering the composer', async () => {
    vi.spyOn(assistantApi, 'status').mockResolvedValue({ enabled: false, provider: 'inception', model: 'mercury-2.5' });
    setup('ru');
    expect(await screen.findByText('Помощник для этого проекта выключен.')).toBeTruthy();
    expect(screen.queryByLabelText('Ваш вопрос')).toBeNull();
  });
});
