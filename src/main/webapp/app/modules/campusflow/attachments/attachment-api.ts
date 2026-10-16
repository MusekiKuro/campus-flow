import axios from 'axios';
import type { AttachmentDTO } from 'app/shared/api/campusflow';

export const filenameFromContentDisposition = (value: string | undefined): string | undefined => {
  if (!value) return undefined;
  const extended = /(?:^|;)\s*filename\*\s*=\s*UTF-8''([^;]+)/i.exec(value)?.[1]?.trim();
  if (extended) {
    try {
      const decoded = decodeURIComponent(extended.replace(/^"|"$/g, ''));
      if (decoded && !hasControlCharacter(decoded)) return decoded;
    } catch {
      // Fall through to the ASCII filename that the server also supplies.
    }
  }
  const fallback = /(?:^|;)\s*filename\s*=\s*(?:"([^"]*)"|([^;]*))/i.exec(value);
  const filename = (fallback?.[1] ?? fallback?.[2])?.trim();
  return filename && !hasControlCharacter(filename) ? filename : undefined;
};

const hasControlCharacter = (value: string): boolean =>
  Array.from(value).some(character => {
    const code = character.codePointAt(0) ?? 0;
    return code < 32 || code === 127;
  });

const contentDisposition = (headers: unknown): string | undefined => {
  if (!headers || typeof headers !== 'object') return undefined;
  const candidate = headers as { get?: (name: string) => unknown; 'content-disposition'?: unknown; ContentDisposition?: unknown };
  const value = candidate.get?.('content-disposition') ?? candidate['content-disposition'] ?? candidate.ContentDisposition;
  return typeof value === 'string' ? value : undefined;
};

export type AttachmentDownload = { blob: Blob; filename: string };

export const attachmentApi = {
  async list(projectId: number, taskId?: number, signal?: AbortSignal): Promise<AttachmentDTO[]> {
    return (
      await axios.get<AttachmentDTO[]>('api/attachments', {
        params: { projectId, ...(taskId === undefined ? {} : { taskId }) },
        signal,
      })
    ).data;
  },
  async upload(projectId: number, file: File, taskId?: number, signal?: AbortSignal): Promise<AttachmentDTO> {
    const body = new FormData();
    body.append('projectId', String(projectId));
    if (taskId !== undefined) body.append('taskId', String(taskId));
    body.append('file', file);
    return (await axios.post<AttachmentDTO>('api/attachments', body, { signal })).data;
  },
  async download(id: number, signal?: AbortSignal): Promise<AttachmentDownload> {
    const response = await axios.get<Blob>(`api/attachments/${id}/content`, { responseType: 'blob', signal });
    const filename = filenameFromContentDisposition(contentDisposition(response.headers));
    if (!filename) throw new Error('The authorized response did not provide a safe content disposition filename.');
    return { blob: response.data, filename };
  },
  async remove(id: number, expectedVersion: number, signal?: AbortSignal): Promise<void> {
    await axios.delete(`api/attachments/${id}`, { params: { expectedVersion }, signal });
  },
};
