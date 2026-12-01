import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import type { CategoryDTO, MilestoneTemplateDTO, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { adminApi } from './admin-api';
import { MilestoneTemplates, blankItem, templateFormValid } from './templates';
import { templateApi } from './templates-api';
import { templateText } from './templates-copy';
import { MilestoneTemplateApply } from '../milestones/milestone-template-apply';

const template: MilestoneTemplateDTO = {
  id: 5,
  nameKk: 'Үлгі',
  nameRu: 'Шаблон',
  nameEn: 'Course plan',
  active: true,
  version: 2,
  createdAt: '2026-12-01T00:00:00Z',
  updatedAt: '2026-12-01T00:00:00Z',
  items: [
    { id: 1, sortOrder: 0, titleKk: 'А', titleRu: 'Б', titleEn: 'Prototype', relativePercent: 40 },
    { id: 2, sortOrder: 1, titleKk: 'А2', titleRu: 'Б2', titleEn: 'Final report', relativePercent: 100 },
  ],
};
const category: CategoryDTO = { id: 4, nameKk: 'Санат', nameRu: 'Категория', nameEn: 'Category', active: true, version: 0 };
const project = { id: 9, categoryId: 4, deadline: '2026-12-31', status: 'DRAFT' } as ProjectDTO;

const renderWith = (node: React.ReactNode, currentLocale = 'en') =>
  render(
    <Provider
      store={configureStore({
        reducer: { authentication, locale },
        preloadedState: {
          authentication: {
            ...initialState,
            account: {
              id: 1,
              firstName: 'A',
              lastName: 'B',
              email: 'a@b.test',
              role: 'ADMIN',
              preferredLocale: 'en',
              enabled: true,
              version: 0,
            },
            isAuthenticated: true,
            sessionHasBeenFetched: true,
          },
          locale: { currentLocale, loadedKeys: [currentLocale], lastChange: 0 },
        },
      })}
    >
      {node}
    </Provider>,
  );

beforeEach(() => {
  vi.spyOn(templateApi, 'list').mockResolvedValue([template]);
  vi.spyOn(adminApi, 'categories').mockResolvedValue([category]);
});
afterEach(() => vi.restoreAllMocks());

describe('template form validation', () => {
  it('requires names, titles and percentages within 1..100', () => {
    const filled = { ...blankItem(50), titleKk: 'a', titleRu: 'b', titleEn: 'c' };
    const form = {
      categoryId: '',
      nameKk: 'a',
      nameRu: 'b',
      nameEn: 'c',
      descriptionKk: '',
      descriptionRu: '',
      descriptionEn: '',
      active: true,
      items: [filled],
    };
    expect(templateFormValid(form)).toBe(true);
    expect(templateFormValid({ ...form, items: [] })).toBe(false);
    expect(templateFormValid({ ...form, items: [{ ...filled, relativePercent: 101 }] })).toBe(false);
    expect(templateFormValid({ ...form, items: [{ ...filled, relativePercent: 0 }] })).toBe(false);
    expect(templateFormValid({ ...form, nameRu: ' ' })).toBe(false);
  });

  it('ships non-empty copy for every locale', () => {
    for (const code of ['kk', 'ru', 'en'] as const) {
      expect(templateText(code, 'applyButton')).not.toBe('');
      expect(templateText(code, 'itemsCount', { count: 3 })).toContain('3');
    }
  });
});

describe('admin template page', () => {
  it('lists templates and creates a new one through the API', async () => {
    const create = vi.spyOn(templateApi, 'create').mockResolvedValue(template);
    renderWith(<MilestoneTemplates />);
    await screen.findByText('Course plan');
    fireEvent.click(screen.getByRole('button', { name: 'Create template' }));
    fireEvent.change(screen.getByLabelText('Name (Kazakh)'), { target: { value: 'Жаңа' } });
    fireEvent.change(screen.getByLabelText('Name (Russian)'), { target: { value: 'Новый' } });
    fireEvent.change(screen.getByLabelText('Name (English)'), { target: { value: 'New' } });
    fireEvent.change(screen.getByLabelText('Title (Kazakh)'), { target: { value: 'Кезең' } });
    fireEvent.change(screen.getByLabelText('Title (Russian)'), { target: { value: 'Этап' } });
    fireEvent.change(screen.getByLabelText('Title (English)'), { target: { value: 'Stage' } });
    fireEvent.change(screen.getByLabelText('Due at, % of the time until the project deadline'), { target: { value: '60' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save template' }));
    await waitFor(() => expect(create).toHaveBeenCalledTimes(1));
    expect(create.mock.calls[0][0]).toMatchObject({
      nameEn: 'New',
      active: true,
      items: [{ titleEn: 'Stage', relativePercent: 60 }],
    });
  });

  it('does not submit an invalid percentage', async () => {
    const create = vi.spyOn(templateApi, 'create').mockResolvedValue(template);
    renderWith(<MilestoneTemplates />);
    await screen.findByText('Course plan');
    fireEvent.click(screen.getByRole('button', { name: 'Create template' }));
    for (const label of ['Name (Kazakh)', 'Name (Russian)', 'Name (English)', 'Title (Kazakh)', 'Title (Russian)', 'Title (English)']) {
      fireEvent.change(screen.getByLabelText(label), { target: { value: 'x' } });
    }
    fireEvent.change(screen.getByLabelText('Due at, % of the time until the project deadline'), { target: { value: '150' } });
    fireEvent.submit(screen.getByRole('button', { name: 'Save template' }).closest('form') as HTMLFormElement);
    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(create).not.toHaveBeenCalled();
  });

  it('deletes with the current version after confirmation', async () => {
    const remove = vi.spyOn(templateApi, 'remove').mockResolvedValue();
    renderWith(<MilestoneTemplates />);
    await screen.findByText('Course plan');
    fireEvent.click(screen.getByRole('button', { name: 'Delete: Course plan' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm deletion' }));
    await waitFor(() => expect(remove).toHaveBeenCalledWith(5, 2));
  });
});

describe('leader template application', () => {
  const preview = {
    templateId: 5,
    locale: 'en' as const,
    today: '2026-12-01',
    projectDeadline: '2026-12-31',
    items: [
      { sortOrder: 0, title: 'Prototype', description: 'Prototype', relativePercent: 40, deadline: '2026-12-13' },
      { sortOrder: 1, title: 'Final report', description: 'Final report', relativePercent: 100, deadline: '2026-12-31' },
    ],
  };

  it('previews dates and applies the template once confirmed', async () => {
    const previewSpy = vi.spyOn(templateApi, 'preview').mockResolvedValue(preview);
    const apply = vi.spyOn(templateApi, 'apply').mockResolvedValue([]);
    const onApplied = vi.fn();
    renderWith(<MilestoneTemplateApply project={project} onApplied={onApplied} />);
    fireEvent.click(screen.getByRole('button', { name: 'Fill stages from a template' }));
    await screen.findByText('Prototype');
    expect(templateApi.list).toHaveBeenCalledWith({ categoryId: 4, active: true }, expect.any(AbortSignal));
    expect(previewSpy).toHaveBeenCalledWith(9, 5, 'en', expect.any(AbortSignal));
    expect(screen.getAllByRole('listitem')).toHaveLength(2);
    fireEvent.click(screen.getByRole('button', { name: 'Add these stages' }));
    await waitFor(() => expect(apply).toHaveBeenCalledWith(9, { templateId: 5, locale: 'en' }));
    await waitFor(() => expect(onApplied).toHaveBeenCalled());
  });

  it('reloads the preview in the chosen stage language', async () => {
    const previewSpy = vi.spyOn(templateApi, 'preview').mockResolvedValue(preview);
    renderWith(<MilestoneTemplateApply project={project} onApplied={vi.fn()} />);
    fireEvent.click(screen.getByRole('button', { name: 'Fill stages from a template' }));
    await screen.findByText('Prototype');
    fireEvent.change(screen.getByLabelText('Language of the stages'), { target: { value: 'ru' } });
    await waitFor(() => expect(previewSpy).toHaveBeenLastCalledWith(9, 5, 'ru', expect.any(AbortSignal)));
  });

  it('shows a message when no template fits the project', async () => {
    vi.spyOn(templateApi, 'list').mockResolvedValue([]);
    renderWith(<MilestoneTemplateApply project={project} onApplied={vi.fn()} />);
    fireEvent.click(screen.getByRole('button', { name: 'Fill stages from a template' }));
    expect(await screen.findByText('No templates are available for this project.')).toBeTruthy();
  });
});
