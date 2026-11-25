import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { downloadCsvExport } from './csv-export';

afterEach(() => vi.restoreAllMocks());

describe('downloadCsvExport', () => {
  it('downloads CSV blob with content-disposition filename and revokes object URL', async () => {
    const blob = new Blob(['\uFEFFid,title\n1,Test'], { type: 'text/csv' });
    const getSpy = vi.spyOn(axios, 'get').mockResolvedValue({
      data: blob,
      headers: { 'content-disposition': 'attachment; filename="grades-ru.csv"' },
    } as never);
    const createObjectURL = vi.fn(() => 'blob:csv-1');
    const revokeObjectURL = vi.fn();
    vi.stubGlobal('URL', { createObjectURL, revokeObjectURL });
    const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});

    await downloadCsvExport('api/mentor/exports/grades.csv', { lang: 'ru', status: undefined }, 'fallback.csv');

    expect(getSpy).toHaveBeenCalledWith('api/mentor/exports/grades.csv', {
      params: { lang: 'ru' },
      responseType: 'blob',
    });
    expect(createObjectURL).toHaveBeenCalledWith(blob);
    expect(clickSpy).toHaveBeenCalledTimes(1);
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:csv-1');
  });

  it('falls back to default filename when content-disposition is missing', async () => {
    const blob = new Blob(['id\n1'], { type: 'text/csv' });
    vi.spyOn(axios, 'get').mockResolvedValue({ data: blob, headers: {} } as never);
    vi.stubGlobal('URL', { createObjectURL: vi.fn(() => 'blob:csv-2'), revokeObjectURL: vi.fn() });
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {});

    await downloadCsvExport('api/admin/exports/grades.csv', { lang: 'en' }, 'admin-grades-en.csv');
    expect(axios.get).toHaveBeenCalledWith('api/admin/exports/grades.csv', {
      params: { lang: 'en' },
      responseType: 'blob',
    });
  });
});
