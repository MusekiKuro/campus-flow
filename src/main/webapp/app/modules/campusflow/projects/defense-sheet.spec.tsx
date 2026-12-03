import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { Locale, ProjectDefenseSheetDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { DefenseSheetPage } from './defense-sheet';
import { projectApi } from './project-api';

const completedSheet: ProjectDefenseSheetDTO = {
  projectId: 42,
  title: 'Campus Solar Grid',
  description: 'Smart microgrid monitoring for university buildings.',
  status: 'COMPLETED',
  teamName: 'Helios',
  category: { id: 3, nameKk: 'Энергетика', nameRu: 'Энергетика', nameEn: 'Energy', active: true },
  mentor: { id: 9, firstName: 'Dana', lastName: 'Mentor' },
  startDate: '2026-09-01',
  deadline: '2026-10-20',
  progressPercent: 100,
  totalTasks: 10,
  doneTasks: 10,
  completedAt: '2026-10-19T14:00:00Z',
  generatedAt: '2026-10-20T09:00:00Z',
  members: [
    {
      user: { id: 7, firstName: 'Aliya', lastName: 'Nurlan' },
      teamRole: 'LEADER',
      joinedAt: '2026-09-01T08:00:00Z',
      doneTaskCount: 6,
      totalTaskCount: 6,
      commentCount: 4,
      attachmentCount: 2,
    },
  ],
  completedMilestones: [
    {
      id: 11,
      projectId: 42,
      title: 'Prototype Demo',
      description: 'Live microgrid telemetry demo',
      deadline: '2026-10-10',
      status: 'DONE',
      overdue: false,
      completedAt: '2026-10-09T12:00:00Z',
      version: 1,
    },
  ],
  attachments: [
    {
      id: 21,
      projectId: 42,
      fileName: 'final-slides.pdf',
      contentType: 'application/pdf',
      sizeBytes: 204800,
      uploader: { id: 7, firstName: 'Aliya', lastName: 'Nurlan' },
      createdAt: '2026-10-18T10:00:00Z',
      version: 1,
    },
  ],
  evaluation: {
    id: 5,
    projectId: 42,
    mentor: { id: 9, firstName: 'Dana', lastName: 'Mentor' },
    ideaScore: 13,
    implementationScore: 27,
    taskScore: 18,
    technicalScore: 17,
    presentationScore: 14,
    totalScore: 89,
    feedback: 'Strong hardware telemetry and clean architecture.',
    createdAt: '2026-10-19T14:00:00Z',
  },
};

const renderDefenseSheet = (path = '/projects/42/defense-sheet', currentLocale: Locale = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: {
        ...initialState,
        isAuthenticated: true,
        sessionHasBeenFetched: true,
        account: { id: 7, firstName: 'Aliya', role: 'STUDENT' as const },
      },
      locale: { currentLocale, loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/projects/:id/defense-sheet" element={<DefenseSheetPage />} />
        </Routes>
      </MemoryRouter>
    </Provider>,
  );
};

afterEach(() => vi.restoreAllMocks());

describe('DefenseSheetPage', () => {
  it('renders completed defense sheet with evaluation and triggers window.print()', async () => {
    vi.spyOn(projectApi, 'defenseSheet').mockResolvedValue(completedSheet);
    const printSpy = vi.fn();
    window.print = printSpy;

    renderDefenseSheet('/projects/42/defense-sheet', 'en');

    expect(await screen.findByRole('heading', { name: 'Campus Solar Grid' })).toBeTruthy();
    expect(screen.getByText('89 / 100')).toBeTruthy();
    expect(screen.getByText('Prototype Demo')).toBeTruthy();
    expect(screen.getByText('final-slides.pdf')).toBeTruthy();
    expect(screen.getByText('Strong hardware telemetry and clean architecture.')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Print / Save as PDF' }));
    expect(printSpy).toHaveBeenCalledTimes(1);

    const tableWraps = document.querySelectorAll('.cf-defense-table-wrap > table.cf-defense-table');
    expect(tableWraps).toHaveLength(2);
  });

  it('renders blank rubric for REVIEW project without evaluation and supports ru/kk locales', async () => {
    vi.spyOn(projectApi, 'defenseSheet').mockResolvedValue({
      ...completedSheet,
      status: 'REVIEW',
      mentor: undefined,
      completedAt: undefined,
      completedMilestones: [],
      attachments: [],
      evaluation: undefined,
    });

    renderDefenseSheet('/projects/42/defense-sheet', 'ru');
    expect(await screen.findByText('Бланк рубрики для защитной комиссии (проект ещё не оценён).')).toBeTruthy();
    expect(screen.getByText('Нет закрытых этапов.')).toBeTruthy();
    expect(screen.getByText('Вложения отсутствуют.')).toBeTruthy();

    renderDefenseSheet('/projects/42/defense-sheet', 'kk');
    expect(await screen.findByText('Қорғау комиссиясына арналған бос рубрика (жоба әлі бағаланбаған).')).toBeTruthy();
  });

  it('handles invalid id and 403/404 API errors', async () => {
    renderDefenseSheet('/projects/abc/defense-sheet', 'en');
    expect(await screen.findByRole('alert')).toBeTruthy();

    vi.spyOn(projectApi, 'defenseSheet').mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    renderDefenseSheet('/projects/42/defense-sheet', 'en');
    await waitFor(() => expect(screen.getAllByRole('alert').length).toBeGreaterThan(0));
  });
});
