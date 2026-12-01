import axios from 'axios';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as csvExport from '../shared/csv-export';
import { adminAnalyticsApi } from './admin-analytics-api';

describe('admin analytics API contract', () => {
  afterEach(() => vi.restoreAllMocks());

  it('sends no parameters for all time and from/to for a period', async () => {
    const get = vi.spyOn(axios, 'get').mockResolvedValue({ data: {} });
    await adminAnalyticsApi.mentors();
    await adminAnalyticsApi.mentors(undefined, { preset: 'AUTUMN', from: '2026-09-01', to: '2027-01-31' });
    expect(get).toHaveBeenNthCalledWith(1, 'api/admin/analytics/mentors', { params: {}, signal: undefined });
    expect(get).toHaveBeenNthCalledWith(2, 'api/admin/analytics/mentors', {
      params: { from: '2026-09-01', to: '2027-01-31' },
      signal: undefined,
    });
  });

  it('exports under the /api/admin/analytics/ prefix with period and language', async () => {
    const download = vi.spyOn(csvExport, 'downloadCsvExport').mockResolvedValue();
    await adminAnalyticsApi.exportCsv({ preset: 'SPRING', from: '2027-02-01', to: '2027-06-30' }, 'ru');
    await adminAnalyticsApi.exportPdf({ preset: 'ALL' }, 'kk');
    expect(download).toHaveBeenNthCalledWith(
      1,
      'api/admin/analytics/mentors.csv',
      { from: '2027-02-01', to: '2027-06-30', lang: 'ru' },
      'department-analytics-2027-02-01_2027-06-30-ru.csv',
    );
    expect(download).toHaveBeenNthCalledWith(2, 'api/admin/analytics/mentors.pdf', { lang: 'kk' }, 'department-analytics-kk.pdf');
  });
});
