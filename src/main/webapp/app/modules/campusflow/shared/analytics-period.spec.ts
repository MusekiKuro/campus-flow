import { describe, expect, it } from 'vitest';
import { almatyToday, deltaSentence, deltaView, periodParams, presetRange, selectionFor, validatePeriod } from './analytics-period';

describe('period presets (academic year 1 Sep - 31 Aug)', () => {
  it('uses the year that started last September from September to August', () => {
    expect(presetRange('YEAR', '2026-12-01')).toEqual({ from: '2026-09-01', to: '2027-08-31' });
    expect(presetRange('YEAR', '2027-03-15')).toEqual({ from: '2026-09-01', to: '2027-08-31' });
    expect(presetRange('YEAR', '2026-09-01')).toEqual({ from: '2026-09-01', to: '2027-08-31' });
    expect(presetRange('YEAR', '2027-08-31')).toEqual({ from: '2026-09-01', to: '2027-08-31' });
    expect(presetRange('YEAR', '2026-08-31')).toEqual({ from: '2025-09-01', to: '2026-08-31' });
  });

  it('autumn is 1 Sep - 31 Jan and spring is 1 Feb - 30 Jun of the same academic year', () => {
    expect(presetRange('AUTUMN', '2026-12-01')).toEqual({ from: '2026-09-01', to: '2027-01-31' });
    expect(presetRange('AUTUMN', '2027-02-10')).toEqual({ from: '2026-09-01', to: '2027-01-31' });
    expect(presetRange('SPRING', '2026-12-01')).toEqual({ from: '2027-02-01', to: '2027-06-30' });
    expect(presetRange('SPRING', '2027-05-01')).toEqual({ from: '2027-02-01', to: '2027-06-30' });
  });

  it('all time and custom have no preset range and send no parameters', () => {
    expect(presetRange('ALL', '2026-12-01')).toBeUndefined();
    expect(selectionFor('ALL', '2026-12-01')).toEqual({ preset: 'ALL' });
    expect(periodParams({ preset: 'ALL' })).toEqual({});
    expect(periodParams(selectionFor('AUTUMN', '2026-12-01'))).toEqual({ from: '2026-09-01', to: '2027-01-31' });
  });

  it('takes today from the Asia/Almaty calendar, not from UTC', () => {
    // 20:00 UTC on 31 Aug is already 1 Sep in Almaty (UTC+5)
    expect(almatyToday(new Date('2026-08-31T20:00:00Z'))).toBe('2026-09-01');
    expect(almatyToday(new Date('2026-08-31T18:59:00Z'))).toBe('2026-08-31');
    expect(presetRange('YEAR', almatyToday(new Date('2026-08-31T20:00:00Z')))).toEqual({ from: '2026-09-01', to: '2027-08-31' });
  });
});

describe('custom range validation', () => {
  it('mirrors the server: both dates, ordered, at most five years', () => {
    expect(validatePeriod(undefined, '2026-01-01')).toBe('incomplete');
    expect(validatePeriod('2026-01-02', '2026-01-01')).toBe('order');
    expect(validatePeriod('2026-01-01', '2026-01-01')).toBeUndefined();
    expect(validatePeriod('2020-01-01', '2024-12-31')).toBeUndefined();
    expect(validatePeriod('2020-01-01', '2025-01-01')).toBe('tooLong');
  });
});

describe('comparison deltas', () => {
  it('colours by verdict: more completed projects is good, longer reaction time is bad', () => {
    expect(deltaView('completedProjects', 2)).toMatchObject({ symbol: '↑', tone: 'good', text: '+2' });
    expect(deltaView('initialReviewMedianHours', 1.5)).toMatchObject({ symbol: '↑', tone: 'bad', text: '+1.5' });
    expect(deltaView('initialReviewMedianHours', -1.5)).toMatchObject({ symbol: '↓', tone: 'good', text: '-1.5' });
    expect(deltaView('overdueProjects', 3)).toMatchObject({ tone: 'bad' });
    expect(deltaView('averageScore', -4)).toMatchObject({ symbol: '↓', tone: 'bad' });
    expect(deltaView('averageScore', 0)).toMatchObject({ symbol: '=', tone: 'neutral' });
    expect(deltaView('averageScore', undefined)).toBeUndefined();
  });

  it('spells the change out for screen readers in every language', () => {
    expect(deltaSentence('en', 'completedProjects', 2)).toBe('Projects completed: improved by 2');
    expect(deltaSentence('ru', 'initialReviewMedianHours', 1.5)).toBe('Первичная проверка, медиана, ч: ухудшение на 1.5');
    expect(deltaSentence('kk', 'completedProjects', -1)).toBe('Аяқталған жобалар: 1 нашарлады');
    expect(deltaSentence('en', 'averageScore', undefined)).toBe('Average score: no comparison data');
  });
});
