import { describe, expect, it } from 'vitest';

import { formatLocalDate, formatDate, resolveLocale, safeReturnUrl } from '../shared/locale';
import { draftState } from '../shared/draft-state';

describe('CampusFlow locale and private navigation', () => {
  it('uses the first supported browser language and profile preference', () => {
    expect(resolveLocale(['fr-FR', 'ru-KZ', 'en-US'])).toBe('ru');
    expect(resolveLocale(['de-DE'])).toBe('kk');
    expect(resolveLocale(['en-GB'], 'kk')).toBe('kk');
  });

  it('accepts only internal return URLs', () => {
    expect(safeReturnUrl('/projects/12?tab=tasks')).toBe('/projects/12?tab=tasks');
    expect(safeReturnUrl('//evil.example')).toBe('/');
    expect(safeReturnUrl('https://evil.example')).toBe('/');
    expect(safeReturnUrl('/\\evil.example')).toBe('/');
  });

  it('formats kk dates with a numeric month and keeps date-only values timezone-stable', () => {
    expect(formatLocalDate('2026-10-14', 'kk')).toBe('14.10.2026');
    expect(formatLocalDate('2026-10-14', 'kk')).not.toContain('M10');
    expect(formatLocalDate('2026-10-14', 'ru')).not.toBe('14.10.2026');
    expect(formatDate('2026-10-14T12:30:00Z', 'kk')).toMatch(/\d{2}\.\d{2}\.\d{4}/);
  });

  it('keeps drafts for one user and clears them on account change or logout', () => {
    draftState.activate(1);
    draftState.set(1, 'profile', 'self', { firstName: 'Әлия' });
    expect(draftState.get(1, 'profile', 'self')).toEqual({ firstName: 'Әлия' });
    draftState.activate(2);
    expect(draftState.get(1, 'profile', 'self')).toBeUndefined();
    draftState.clear();
    expect(draftState.get(2, 'profile', 'self')).toBeUndefined();
  });

  it('keeps a suspended draft inaccessible when a retry loses its account identity', () => {
    draftState.activate(1);
    draftState.set(1, 'profile', 'self', { firstName: 'Әлия' });
    draftState.suspend(1);
    expect(draftState.get(1, 'profile', 'self')).toBeUndefined();

    draftState.suspend(undefined);
    expect(draftState.get(1, 'profile', 'self')).toBeUndefined();

    draftState.activate(1);
    expect(draftState.get(1, 'profile', 'self')).toEqual({ firstName: 'Әлия' });
    draftState.clear();
  });
});
