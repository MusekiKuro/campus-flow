import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Provider } from 'react-redux';
import type { AccountDTO, AttachmentDTO, Locale, ProjectDTO } from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { attachmentApi } from './attachment-api';
import { AttachmentPanel } from './attachment-panel';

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
  submissionNumber: 1,
  version: 2,
  createdAt: '2026-10-12T08:00:00Z',
  updatedAt: '2026-10-12T08:00:00Z',
};

const attachment = (overrides: Partial<AttachmentDTO> = {}): AttachmentDTO => ({
  id: 31,
  projectId: 7,
  fileName: 'Research report.pdf',
  mediaType: 'application/pdf',
  sizeBytes: 2048,
  uploadedBy: { id: 11, firstName: 'A', lastName: 'B' },
  uploadedAt: '2026-10-12T08:00:00Z',
  version: 3,
  ...overrides,
});

const makeStore = (currentAccount: AccountDTO, currentLocale: Locale = 'en') =>
  configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, account: currentAccount, isAuthenticated: true, sessionHasBeenFetched: true },
      locale: { currentLocale, loadedKeys: [currentLocale], lastChange: 0 },
    },
  });

const setup = (options: { role?: AccountDTO['role']; project?: ProjectDTO; taskId?: number; canWrite?: boolean; locale?: Locale } = {}) => {
  const currentAccount = { ...account, role: options.role ?? 'STUDENT' };
  const store = makeStore(currentAccount, options.locale);
  const view = render(
    <Provider store={store}>
      <AttachmentPanel project={options.project ?? project} taskId={options.taskId} canWrite={options.canWrite ?? true} />
    </Provider>,
  );
  return { ...view, store };
};

beforeEach(() => {
  vi.spyOn(attachmentApi, 'list').mockResolvedValue([]);
  vi.spyOn(attachmentApi, 'upload').mockResolvedValue(attachment());
  vi.spyOn(attachmentApi, 'download').mockResolvedValue({ blob: new Blob(['private']), filename: 'safe.pdf' });
  vi.spyOn(attachmentApi, 'remove').mockResolvedValue(undefined);
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe('AttachmentPanel', () => {
  it('loads all authorized project and task files and labels their actual contexts', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([
      attachment(),
      attachment({ id: 32, fileName: 'Task notes.zip', taskId: 18, mediaType: 'application/zip' }),
    ]);
    setup();
    expect(await screen.findByRole('heading', { name: 'Project files' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Task files' })).toBeTruthy();
    expect(screen.getByText('Research report.pdf')).toBeTruthy();
    expect(screen.getByText('Task notes.zip')).toBeTruthy();
    expect(screen.getAllByText('2,048 bytes')).toHaveLength(2);
    expect(screen.getAllByText('A B')).toHaveLength(2);
    expect(attachmentApi.list).toHaveBeenCalledWith(7, undefined, expect.any(AbortSignal));
  });

  it('uses the explicit task context and never lists another task through this panel', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment({ id: 32, fileName: 'Task notes.zip', taskId: 18 })]);
    setup({ taskId: 18 });
    expect(await screen.findByText('Task notes.zip')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Task files' })).toBeTruthy();
    expect(attachmentApi.list).toHaveBeenCalledWith(7, 18, expect.any(AbortSignal));
  });

  it('uploads to the explicit task context supplied by TaskDetail', async () => {
    setup({ taskId: 18 });
    const file = new File(['task'], 'task-notes.zip', { type: 'application/zip' });
    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: 'Upload file' }));
    await waitFor(() => expect(attachmentApi.upload).toHaveBeenCalledWith(7, file, 18, expect.any(AbortSignal)));
  });

  it('keeps completed material readable and disables upload and deletion', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment()]);
    setup({ project: { ...project, status: 'COMPLETED' }, canWrite: true });
    expect(await screen.findByText('Research report.pdf')).toBeTruthy();
    expect(screen.queryByLabelText('Choose a file')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Delete Research report.pdf' })).toBeNull();
  });

  it('shows deletion only to the uploader or an administrator while the context is writable', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment({ uploadedBy: { id: 13, firstName: 'Other', lastName: 'User' } })]);
    const first = setup();
    expect(await screen.findByText('Research report.pdf')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Delete Research report.pdf' })).toBeNull();
    first.unmount();
    setup({ role: 'ADMIN' });
    expect(await screen.findByRole('button', { name: 'Delete Research report.pdf' })).toBeTruthy();
  });

  it('validates files before upload and keeps the selected file after a 400 response', async () => {
    vi.mocked(attachmentApi.upload).mockRejectedValue({
      isAxiosError: true,
      response: { status: 400, data: { code: 'attachment.invalid' } },
    });
    setup();
    const file = new File(['report'], 'report.pdf', { type: 'application/pdf' });
    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: 'Upload file' }));
    expect((await screen.findByRole('alert')).textContent).toContain(
      'The server rejected this file format or its contents. Choose a valid PDF, DOCX, PPTX, PNG, JPG, or ZIP file.',
    );
    expect(screen.getByText('report.pdf')).toBeTruthy();
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
  });

  const storageLocales = [
    {
      locale: 'en' as const,
      choose: 'Choose a file',
      upload: 'Upload file',
      reload: 'Reload files before resolving',
      messages: [
        'storage has reached its limit',
        'insufficient free disk space',
        'Another file is being saved',
        'storage is temporarily unavailable',
      ],
    },
    {
      locale: 'ru' as const,
      choose: 'Выбрать файл',
      upload: 'Загрузить файл',
      reload: 'Обновить список перед решением',
      messages: ['хранилище вложений достигло лимита', 'недостаточно свободного места', 'сохраняется другой файл', 'временно недоступно'],
    },
    {
      locale: 'kk' as const,
      choose: 'Файл таңдау',
      upload: 'Файлды жүктеу',
      reload: 'Шешім алдында тізімді жаңарту',
      messages: ['қоймасы шегіне жетті', 'бос орын жеткіліксіз', 'басқа файл сақталуда', 'уақытша қолжетімсіз'],
    },
  ];
  const storageErrors = [
    { status: 507, code: 'attachment.storageQuotaExceeded' },
    { status: 507, code: 'attachment.storageSpaceLow' },
    { status: 503, code: 'attachment.storageBusy' },
    { status: 503, code: 'attachment.storageUnavailable' },
  ];

  for (const language of storageLocales) {
    it.each(storageErrors.map((error, index) => ({ ...error, message: language.messages[index] })))(
      'keeps the selected file and permits a manual retry for $code in ' + language.locale,
      async ({ status, code, message }) => {
        vi.mocked(attachmentApi.upload)
          .mockRejectedValueOnce({ isAxiosError: true, response: { status, data: { code } } })
          .mockResolvedValueOnce(attachment({ fileName: 'report.pdf' }));
        setup({ locale: language.locale });
        const file = new File(['report'], 'report.pdf', { type: 'application/pdf' });
        fireEvent.change(await screen.findByLabelText(language.choose), { target: { files: [file] } });
        fireEvent.click(screen.getByRole('button', { name: language.upload }));

        expect((await screen.findByRole('alert')).textContent).toContain(message);
        expect(screen.getByText('report.pdf')).toBeTruthy();
        expect(screen.queryByRole('button', { name: language.reload })).toBeNull();
        expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
        const retry = screen.getByRole('button', { name: language.upload }) as HTMLButtonElement;
        await waitFor(() => expect(retry.disabled).toBe(false));
        fireEvent.click(retry);
        await waitFor(() => expect(attachmentApi.upload).toHaveBeenCalledTimes(2));
      },
    );
  }

  it('keeps write controls closed after the current API context denies an upload', async () => {
    vi.mocked(attachmentApi.upload).mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    setup();
    const file = new File(['report'], 'report.pdf', { type: 'application/pdf' });
    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: 'Upload file' }));
    expect(await screen.findByText(/current access does not allow this upload/i)).toBeTruthy();
    await waitFor(() => expect(screen.queryByLabelText('Choose a file')).toBeNull());
    expect(screen.getByText(/current access does not allow this upload/i)).toBeTruthy();
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
  });

  it('preserves an unknown upload and requires list reload plus explicit user retry', async () => {
    vi.mocked(attachmentApi.upload)
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(attachment({ id: 32, fileName: 'report.pdf' }));
    setup();
    const file = new File(['report'], 'report.pdf', { type: 'application/pdf' });
    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: 'Upload file' }));
    expect(await screen.findByText(/upload result is unknown/i)).toBeTruthy();
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
    expect(screen.getByText('report.pdf')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Reload files before resolving' }));
    expect(await screen.findByRole('button', { name: 'Retry upload explicitly' })).toBeTruthy();
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Retry upload explicitly' }));
    await waitFor(() => expect(attachmentApi.upload).toHaveBeenCalledTimes(2));
  });

  it('preserves a 409 upload draft until the user reads the latest list and explicitly resolves it', async () => {
    vi.mocked(attachmentApi.upload).mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } });
    setup();
    const file = new File(['report'], 'report.pdf', { type: 'application/pdf' });
    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: 'Upload file' }));
    expect(await screen.findByText(/upload conflicted with a server change/i)).toBeTruthy();
    expect(screen.getByText('report.pdf')).toBeTruthy();
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Reload files before resolving' }));
    expect(await screen.findByRole('button', { name: 'Retry upload explicitly' })).toBeTruthy();
    expect(attachmentApi.upload).toHaveBeenCalledTimes(1);
  });

  it('does not upload a selected file when the user cancels', async () => {
    setup();
    const file = new File(['report'], 'report.pdf', { type: 'application/pdf' });
    fireEvent.change(await screen.findByLabelText('Choose a file'), { target: { files: [file] } });
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByText('report.pdf')).toBeNull();
    expect(attachmentApi.upload).not.toHaveBeenCalled();
  });

  it('clears private file data and aborts an old read when the account changes', async () => {
    let resolveOld: ((value: AttachmentDTO[]) => void) | undefined;
    let oldSignal: AbortSignal | undefined;
    let readCount = 0;
    vi.mocked(attachmentApi.list).mockImplementation((_projectId, _taskId, signal) => {
      if (readCount++ === 0) {
        oldSignal = signal;
        return new Promise(resolve => {
          resolveOld = resolve;
        });
      }
      return Promise.resolve([]);
    });
    const view = setup();
    await waitFor(() => expect(resolveOld).toBeDefined());
    const anotherAccount = { ...account, id: 12, email: 'c@example.test' };
    view.rerender(
      <Provider store={makeStore(anotherAccount)}>
        <AttachmentPanel project={project} canWrite />
      </Provider>,
    );
    expect(await screen.findByText('No project files are attached.')).toBeTruthy();
    expect(screen.queryByText('Research report.pdf')).toBeNull();
    expect(oldSignal?.aborted).toBe(true);
    resolveOld?.([attachment({ fileName: 'Private old account.pdf' })]);
    await waitFor(() => expect(screen.queryByText('Private old account.pdf')).toBeNull());
  });

  it('clears selected file and project data when the panel switches task context', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment()]);
    const view = setup();
    expect(await screen.findByText('Research report.pdf')).toBeTruthy();
    const file = new File(['task'], 'task.pdf', { type: 'application/pdf' });
    fireEvent.change(screen.getByLabelText('Choose a file'), { target: { files: [file] } });
    view.rerender(
      <Provider store={view.store}>
        <AttachmentPanel project={project} taskId={18} canWrite />
      </Provider>,
    );
    expect(screen.queryByText('Research report.pdf')).toBeNull();
    expect(screen.queryByText('task.pdf')).toBeNull();
    expect(await screen.findByText('No task files are attached.')).toBeTruthy();
    expect(attachmentApi.list).toHaveBeenLastCalledWith(7, 18, expect.any(AbortSignal));
  });

  it('does not turn a failed list read into a false empty state', async () => {
    vi.mocked(attachmentApi.list).mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    setup();
    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('Files are not available in the current access context.');
    expect(screen.queryByText('No project files are attached.')).toBeNull();
  });

  it('preserves delete context after 409 and retries only after a fresh list and another click', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment()]);
    vi.mocked(attachmentApi.remove)
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 409 } })
      .mockResolvedValueOnce(undefined);
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Delete Research report.pdf' }));
    expect(await screen.findByText(/changed on the server/i)).toBeTruthy();
    expect(attachmentApi.remove).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Reload files and review delete' }));
    expect(await screen.findByText(/review the current row before deleting again/i)).toBeTruthy();
    expect(attachmentApi.remove).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Delete Research report.pdf' }));
    await waitFor(() => expect(attachmentApi.remove).toHaveBeenCalledTimes(2));
    expect(attachmentApi.remove).toHaveBeenLastCalledWith(31, 3, expect.any(AbortSignal));
  });

  it('uses an authorized blob download and revokes its temporary URL', async () => {
    const createObjectURL = vi.fn(() => 'blob:private-file');
    const revokeObjectURL = vi.fn();
    vi.stubGlobal('URL', { ...URL, createObjectURL, revokeObjectURL });
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment()]);
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Download Research report.pdf' }));
    await waitFor(() => expect(attachmentApi.download).toHaveBeenCalledWith(31, expect.any(AbortSignal)));
    expect(createObjectURL).toHaveBeenCalledWith(expect.any(Blob));
    expect(click).toHaveBeenCalled();
    expect(document.querySelector('a[download="safe.pdf"]')).toBeNull();
    await waitFor(() => expect(revokeObjectURL).toHaveBeenCalledWith('blob:private-file'));
  });

  it('does not announce a failed private download as successful', async () => {
    vi.mocked(attachmentApi.list).mockResolvedValue([attachment()]);
    vi.mocked(attachmentApi.download).mockRejectedValue(new Error('offline'));
    setup();
    fireEvent.click(await screen.findByRole('button', { name: 'Download Research report.pdf' }));
    expect((await screen.findByRole('alert')).textContent).toContain('The file could not be downloaded. Check your access and try again.');
    expect(screen.queryByText('Download complete')).toBeNull();
  });
});
