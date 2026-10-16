import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { attachmentApi, filenameFromContentDisposition } from './attachment-api';

afterEach(() => vi.restoreAllMocks());

describe('attachmentApi', () => {
  it('lists project and task files by project context, or narrows to an explicit task', async () => {
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: [] } as never);
    await attachmentApi.list(7);
    await attachmentApi.list(7, 18, new AbortController().signal);
    expect(get).toHaveBeenNthCalledWith(1, 'api/attachments', { params: { projectId: 7 }, signal: undefined });
    expect(get).toHaveBeenNthCalledWith(2, 'api/attachments', { params: { projectId: 7, taskId: 18 }, signal: expect.any(AbortSignal) });
  });

  it('uploads a multipart FormData body without setting its boundary header', async () => {
    const file = new File(['contents'], 'report.pdf', { type: 'application/pdf' });
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: { id: 31 } } as never);
    await attachmentApi.upload(7, file);
    const [url, body, config] = post.mock.calls[0];
    expect(url).toBe('api/attachments');
    expect(body).toBeInstanceOf(FormData);
    expect((body as FormData).get('projectId')).toBe('7');
    expect((body as FormData).get('taskId')).toBeNull();
    expect((body as FormData).get('file')).toBe(file);
    expect(config).toEqual({ signal: undefined });
    expect((config as { headers?: Record<string, string> }).headers?.['Content-Type']).toBeUndefined();
  });

  it('uploads a task attachment with the explicit task id', async () => {
    const post = vi.spyOn(axios, 'post').mockResolvedValue({ data: { id: 31 } } as never);
    await attachmentApi.upload(7, new File(['x'], 'x.zip'), 18);
    const body = post.mock.calls[0][1] as FormData;
    expect(body.get('projectId')).toBe('7');
    expect(body.get('taskId')).toBe('18');
  });

  it('downloads authorized bytes and uses the server safe content disposition filename', async () => {
    const blob = new Blob(['private bytes'], { type: 'application/pdf' });
    const get = vi.spyOn(axios, 'get').mockResolvedValue({
      data: blob,
      headers: { 'content-disposition': "attachment; filename=report.pdf; filename*=UTF-8''final%20report.pdf" },
    } as never);
    await expect(attachmentApi.download(31)).resolves.toEqual({ blob, filename: 'final report.pdf' });
    expect(get).toHaveBeenCalledWith('api/attachments/31/content', { responseType: 'blob' });
  });

  it('refuses to invent a filename when the safe response header is absent', async () => {
    vi.spyOn(axios, 'get').mockResolvedValue({ data: new Blob(['private']), headers: {} } as never);
    await expect(attachmentApi.download(31)).rejects.toThrow('content disposition');
  });

  it('decodes UTF-8 safe filenames and falls back to the sanitized filename parameter', () => {
    expect(filenameFromContentDisposition("attachment; filename=report.pdf; filename*=UTF-8''%D0%BE%D1%82%D1%87%D1%91%D1%82.pdf")).toBe(
      'отчёт.pdf',
    );
    expect(filenameFromContentDisposition('attachment; filename="safe name.pdf"')).toBe('safe name.pdf');
  });

  it('deletes with the exact version read from metadata', async () => {
    const del = vi.spyOn(axios, 'delete').mockResolvedValue({ status: 204 } as never);
    await attachmentApi.remove(31, 4);
    expect(del).toHaveBeenCalledWith('api/attachments/31', { params: { expectedVersion: 4 } });
  });
});
